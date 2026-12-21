#!/usr/bin/env python3
"""도시 대표 사진 데이터셋(TSV + 이미지 파일) 생성 스크립트 (API-PREF-4 recommendCity.imageUrl, #97).

출처
  - 사진        : Pixabay API (https://pixabay.com/api/docs/) — Content License 는 저작자 표시가
                  필요 없고, API 규칙은 핫링크를 금지하는 대신 "쓰려면 서버에 내려받으라"고 한다.
                  업로드할 파일은 로컬에만 저장한다. 출처 필드는 API 에 내보내지
                  않는다(사용자 결정, docs/spec-index.md). Wikidata 등 저작자 표시가 필요한 출처는
                  한 장이라도 섞지 않는다 — 섞는 순간 출처 필드가 다시 필요해진다.
  - 도시 영문명 : GeoNames cities5000 (asciiname) — Pixabay 검색어로 쓴다
  - 국가 영문명 : CLDR en/territories.json — 검색어에 붙여 동명 도시를 가른다

산출물
  src/main/resources/data/locations/city_images.tsv : cityId  objectKey  source  sourceId
  <work-dir>/images/<cityId>.jpg                     : 버킷에 올릴 파일 (저장소에는 넣지 않는다)

대상
  cities.tsv 의 도시 중 인구 --min-population(기본 200,000) 이상 + 각국 수도(GeoNames PPLC).
  실측(2026-10-14, 400개 표본): 도시명이 태그에 있는 사진은 100만 이상 도시 77%, 10만 이상 41%,
  관광 도시 40곳 100%, 수도 77%. 롱테일은 약하므로 폴백(도시 → 수도 → 빈 문자열)은 앱이 맡는다.

선정 규칙 (Pixabay 검색은 퍼지 매칭이라 결과 수만 믿으면 안 된다 — "Lisala Congo" 가 콩고 새 사진을 돌려준다)
  1. "<도시 영문명> <국가 영문명>" 으로 검색 (photo, 가로, safesearch, 인기순, 100건)
  2. 태그에 도시명이 **단어 단위로 완전히** 들어 있는 사진만 후보 (부분 일치는 "Aba" 가 "Aba
     prefecture" 에 걸리는 오탐을 낸다)
  3. 후보 중 경관 키워드(city/skyline/temple/…) 태그가 있는 것을 우선, 그다음 좋아요 순
  4. 없으면 그 도시는 TSV 에 넣지 않는다 (앱이 수도로 폴백)

수동 덮어쓰기
  TSV 에서 source 가 pixabay 가 아닌 행(예: manual)은 다시 검색하지 않고 그대로 보존한다. 관광
  상위 도시의 사진이 마음에 들지 않으면 그 행의 sourceId 를 바꾸고 이미지를 직접 올린 뒤 source 를
  manual 로 적는다.

사용법
  신규 생성은 PIXABAY_API_KEY 환경변수를 설정한 뒤 실행한다.
  python3 scripts/build-location-images.py [--min-population 200000] [--limit N]
      [--work-dir build/location-images]

  이미 확보한 사진을 복구할 때는 백업 TSV와 아래 입력 중 하나를 지정한다.
  python3 scripts/build-location-images.py --restore-tsv <백업.tsv> --work-dir <빈 디렉터리>
      (--source-dir <cityId.jpg 파일이 있는 폴더> | --source-base-url https://<기존 CDN 루트>
       | --pixabay-city-id <도시 ID>)

  복구는 성공한 JPEG와 매핑만 <work-dir>/images 및 <work-dir>/city_images.tsv에 저장한다.
  원본 TSV와 앱 데이터는 수정하지 않는다. 공개 URL에는 기존 objectKey를 붙인다.
  Pixabay API로 원본을 재조회하려면 키를 설정하고 도시 하나를 명시한다. 대량 수집에 사용하지 않는다.
  모든 모드는 로컬 파일만 생성하며 표준 라이브러리만 사용한다.
"""

import argparse
import csv
import datetime
import io
import json
import os
import shutil
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from http.client import HTTPException
from pathlib import Path

GEONAMES_CITIES = "https://download.geonames.org/export/dump/cities5000.zip"
CLDR_TERRITORIES_EN = (
    "https://raw.githubusercontent.com/unicode-org/cldr-json/main/"
    "cldr-json/cldr-localenames-full/main/en/territories.json"
)
PIXABAY_API = "https://pixabay.com/api/"
USER_AGENT = "Yeolo-BE location-images builder"

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA_DIR = os.path.join(REPO_ROOT, "src", "main", "resources", "data", "locations")
CITIES_TSV = os.path.join(DATA_DIR, "cities.tsv")
OUT_TSV = os.path.join(DATA_DIR, "city_images.tsv")
OBJECT_KEY_PREFIX = "locations/cities"
SOURCE_PIXABAY = "pixabay"

# 경관 사진을 우선하기 위한 태그 키워드. 하나라도 태그에 포함되면 "경관" 후보로 본다.
SCENERY_WORDS = (
    "city", "town", "cityscape", "skyline", "architecture", "landmark", "building", "old town",
    "downtown", "temple", "shrine", "castle", "palace", "cathedral", "church", "mosque", "bridge",
    "tower", "street", "square", "monument", "harbor", "harbour", "port", "river", "lake", "beach",
    "coast", "mountain", "aerial", "panorama", "night", "travel", "tourism", "park", "ruins",
)
REQUEST_INTERVAL_SEC = 0.65  # 분당 100회 제한 아래로


def download(url, dest):
    if os.path.exists(dest) and os.path.getsize(dest) > 0:
        return dest
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=120) as resp, open(dest, "wb") as f:
        while chunk := resp.read(1 << 20):
            f.write(chunk)
    return dest


def load_geonames(work_dir):
    """cities5000 → {geonameid: (asciiname, countryCode, isCapital)}"""
    path = download(GEONAMES_CITIES, os.path.join(work_dir, "cities5000.zip"))
    result = {}
    with zipfile.ZipFile(path) as z, z.open("cities5000.txt") as raw:
        for line in io.TextIOWrapper(raw, encoding="utf-8"):
            cols = line.rstrip("\n").split("\t")
            if len(cols) < 15:
                continue
            result[cols[0]] = (cols[2] or cols[1], cols[8], cols[7] == "PPLC")
    return result


def load_country_names_en(work_dir):
    path = download(CLDR_TERRITORIES_EN, os.path.join(work_dir, "territories-en.json"))
    with open(path, encoding="utf-8") as f:
        territories = json.load(f)["main"]["en"]["localeDisplayNames"]["territories"]
    return {code: name for code, name in territories.items() if "-alt-" not in code}


def read_tsv(path):
    rows = []
    if not os.path.exists(path):
        return rows
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if not line or line.startswith("#"):
                continue
            rows.append(line.split("\t"))
    return rows


def select_targets(min_population, geonames):
    targets = []
    for city_id, _name_ko, _name_en, country, population in read_tsv(CITIES_TSV):
        info = geonames.get(city_id)
        if info is None or info[1] != country:
            sys.exit(f"GeoNames 도시 소속 확인 필요: {country}/{city_id}")
        if int(population) >= min_population or info[2]:
            targets.append(city_id)
    return targets


def pixabay_search(api_key, query, cache_path, *, image_id=None):
    """API 응답을 24시간 캐시하고 만료된 이미지 링크는 다시 조회한다."""
    if os.path.exists(cache_path) and time.time() - os.path.getmtime(cache_path) < 86400:
        with open(cache_path, encoding="utf-8") as f:
            return json.load(f)
    if image_id is not None:
        params = {"key": api_key, "id": image_id}
    else:
        params = {
            "key": api_key, "q": query[:100], "image_type": "photo", "orientation": "horizontal",
            "safesearch": "true", "order": "popular", "per_page": 100,
        }
    url = PIXABAY_API + "?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=30) as resp:
                hits = json.load(resp).get("hits", [])
            break
        except urllib.error.HTTPError as e:
            if e.code == 429:  # 분당 제한 — 한 번 쉬고 다시
                time.sleep(60)
                continue
            if e.code < 500 or attempt == 3:
                sys.exit(f"Pixabay 요청 실패 (HTTP {e.code})")
            time.sleep(5)
        except (OSError, HTTPException, ValueError):
            if attempt == 3:
                # 원본 예외에 API 키가 포함된 요청 URL이 들어갈 수 있다.
                sys.exit("Pixabay 요청 실패")
            time.sleep(5)
    else:
        sys.exit("Pixabay 요청 한도 초과")
    os.makedirs(os.path.dirname(cache_path), exist_ok=True)
    with open(cache_path, "w", encoding="utf-8") as f:
        json.dump(hits, f, ensure_ascii=False)
    time.sleep(REQUEST_INTERVAL_SEC)
    return hits


def name_matches(tag, name):
    """태그 안에 도시명이 단어 단위로 완전히 들어 있는가. ("tokyo", "tokyo tower" ○ / "aba prefecture" 의 "ab" ×)"""
    words = tag.split()
    name_words = name.split()
    n = len(name_words)
    return any(words[i:i + n] == name_words for i in range(len(words) - n + 1))


def pick(hits, ascii_name):
    name = ascii_name.lower()
    # "New York City" 로 검색해도 태그는 "new york" 인 경우가 많다 — 행정 접미사를 뗀 이름도 허용.
    names = {name}
    for suffix in (" city", " shi", " si"):
        if name.endswith(suffix):
            names.add(name[: -len(suffix)])
    scenery, name_only = [], []
    for hit in hits:
        tags = [t.strip().lower() for t in hit.get("tags", "").split(",")]
        if not any(name_matches(t, n) for t in tags for n in names):
            continue
        if any(w in t for t in tags for w in SCENERY_WORDS):
            scenery.append(hit)
        else:
            name_only.append(hit)
    for bucket in (scenery, name_only):
        if bucket:
            return max(bucket, key=lambda h: h.get("likes", 0))
    return None


def image_urls(hit):
    return [url for url in (hit.get("largeImageURL"), hit.get("webformatURL"))
            if url and url.startswith("https://")]


def is_jpeg(path):
    """HTML 오류 응답 및 전송 중 잘린 JPEG를 걸러낸다."""
    if path.is_symlink() or not path.is_file() or path.stat().st_size < 5:
        return False
    with path.open("rb") as f:
        if f.read(3) != b"\xff\xd8\xff":
            return False
        f.seek(-2, os.SEEK_END)
        return f.read() == b"\xff\xd9"


def fetch_image(urls, dest, *, use_cache=True):
    dest = Path(dest)
    if use_cache and is_jpeg(dest):
        return True
    tmp = dest.with_suffix(".jpg.part")
    for url in urls:
        req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
        try:
            with urllib.request.urlopen(req, timeout=60) as resp, tmp.open("wb") as f:
                mime = resp.headers.get("Content-Type", "").split(";")[0].strip().lower()
                if mime not in ("image/jpeg", "application/octet-stream"):
                    continue
                shutil.copyfileobj(resp, f)
            if is_jpeg(tmp):
                tmp.replace(dest)
                return True
        except (OSError, HTTPException):
            continue
        finally:
            tmp.unlink(missing_ok=True)
    return False


def write_tsv(path, version, rows):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(f"#version\t{version}\n")
        f.write("# cityId\tobjectKey\tsource\tsourceId\n")
        writer = csv.writer(f, delimiter="\t", lineterminator="\n", quoting=csv.QUOTE_NONE,
                            escapechar=None)
        for row in rows:
            writer.writerow(row)


def restore(args, api_key):
    work = Path(args.work_dir)
    if work.exists() and (not work.is_dir() or any(work.iterdir())):
        sys.exit("복구용 --work-dir은 새 경로 또는 빈 디렉터리여야 합니다")
    if args.source_dir and not args.source_dir.is_dir():
        sys.exit("기존 JPEG 폴더를 확인하세요")
    if args.source_base_url:
        url = urllib.parse.urlsplit(args.source_base_url)
        if url.scheme != "https" or not url.hostname or url.username is not None or url.query or url.fragment:
            sys.exit("공개 원본의 HTTPS 루트 URL만 지정하세요")
    if args.pixabay_city_id and not api_key:
        sys.exit("Pixabay 원본 조회에는 PIXABAY_API_KEY 환경변수가 필요합니다")

    cities = {row[0] for row in read_tsv(CITIES_TSV)}
    backup = {}
    for row in read_tsv(args.restore_tsv):
        if len(row) != 4 or not all(value.strip() for value in row):
            sys.exit("백업 TSV 형식 오류")
        city_id, key, source, source_id = row
        if (not city_id.isdecimal() or city_id in backup or key != f"{OBJECT_KEY_PREFIX}/{city_id}.jpg"
                or len(source) > 16
                or (source == SOURCE_PIXABAY and not source_id.isdecimal())):
            sys.exit("백업 TSV에 잘못된 도시 ID, 중복, 객체 경로 또는 사진 ID가 있습니다")
        if city_id in cities:
            backup[city_id] = row

    if args.pixabay_city_id:
        row = backup.get(args.pixabay_city_id)
        if not row or row[2] != SOURCE_PIXABAY:
            sys.exit("백업에서 해당 도시의 Pixabay 사진을 찾을 수 없습니다")
        targets = [row]
    else:
        targets = list(backup.values())[:args.limit]
    if not targets:
        sys.exit("복구할 도시가 없습니다")

    photos = work / "images"
    photos.mkdir(parents=True)
    recovered = []
    for row in targets:
        city_id, key, _, source_id = row
        dest = photos / f"{city_id}.jpg"
        if args.source_dir:
            local = args.source_dir / dest.name
            if is_jpeg(local):
                shutil.copyfile(local, dest)
        elif args.source_base_url:
            fetch_image([f"{args.source_base_url.rstrip('/')}/{key}"], dest)
        else:
            cache = work.parent / "location-pixabay-cache" / f"{source_id}.json"
            hits = pixabay_search(api_key, "", cache, image_id=source_id)
            hit = next((h for h in hits if str(h.get("id")) == source_id), None)
            if hit:
                fetch_image(image_urls(hit), dest)
        if is_jpeg(dest):
            recovered.append(row)
        else:
            print(f"복구 실패 cityId={city_id}", file=sys.stderr)
    if not recovered:
        sys.exit("복구된 사진이 없어 TSV를 생성하지 않았습니다")

    version = args.version or datetime.datetime.now().strftime("restored-%Y%m%d-%H%M%S")
    output = work / "city_images.tsv"
    write_tsv(output, version, recovered)
    print(f"복구 {len(recovered)}/{len(targets)}건, 매핑 {output}")


def main():
    parser = argparse.ArgumentParser(description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--min-population", type=int, default=200_000)
    parser.add_argument("--work-dir", default=os.path.join(REPO_ROOT, "build", "location-images"))
    parser.add_argument("--limit", type=int, default=None, help="앞에서 N개 도시만 처리(점검용)")
    parser.add_argument("--version", default=None,
                        help="데이터셋 버전 (기본: pixabay-YYYYMMDD-<행 수>; 같은 날 재생성해도 행 수가 다르면 재적재된다)")
    parser.add_argument("--restore-tsv", type=Path, help="기존 사진 매핑으로 로컬 복구")
    source = parser.add_mutually_exclusive_group()
    source.add_argument("--source-dir", type=Path, help="기존 <cityId>.jpg 파일이 있는 폴더")
    source.add_argument("--source-base-url", help="기존 공개 사진 서버의 HTTPS 루트")
    source.add_argument("--pixabay-city-id", help="백업의 원본 사진 ID로 복구할 도시 하나")
    args = parser.parse_args()
    if args.limit is not None and args.limit < 1:
        parser.error("--limit은 양수여야 합니다")
    if args.version is not None and (not args.version.strip() or any(c in args.version for c in "\t\r\n")):
        parser.error("버전은 빈 값이나 탭, 개행을 포함할 수 없습니다")
    if bool(args.restore_tsv) != bool(args.source_dir or args.source_base_url or args.pixabay_city_id):
        parser.error("--restore-tsv와 원본 입력 하나를 함께 지정하세요")

    api_key = os.environ.get("PIXABAY_API_KEY")
    if args.restore_tsv:
        return restore(args, api_key)
    if not api_key:
        sys.exit("PIXABAY_API_KEY 환경변수가 필요하다 (커밋하지 말 것)")

    images_dir = os.path.join(args.work_dir, "images")
    cache_dir = os.path.join(args.work_dir, "search-cache")
    os.makedirs(images_dir, exist_ok=True)

    print("1/3 원본 참조 데이터")
    geonames = load_geonames(args.work_dir)
    country_en = load_country_names_en(args.work_dir)
    targets = select_targets(args.min_population, geonames)
    if args.limit:
        targets = targets[: args.limit]
    print(f"  대상 도시 {len(targets)}개 (인구 {args.min_population:,} 이상 + 수도)")

    # 기존 TSV 행은 전부 출발점으로 삼는다. 수동 지정(manual) 행은 다시 검색하지 않고, pixabay 행은 이번
    # 대상이면 다시 계산해 덮어쓴다. --limit 로 일부만 돌려도 나머지 행이 사라지지 않는다. 도시 데이터셋에서
    # 빠진 도시의 사진 행은 앱 로더가 고아로 걸러내므로 여기서 지우지 않아도 된다.
    existing = {row[0]: row for row in read_tsv(OUT_TSV) if len(row) == 4}
    manual = {k for k, row in existing.items() if row[2] != SOURCE_PIXABAY}
    if existing:
        print(f"  기존 {len(existing)}건 (수동 지정 {len(manual)}건 보존)")

    print("2/3 Pixabay 검색·다운로드")
    rows, found, started = dict(existing), 0, time.time()
    for i, city_id in enumerate(targets, 1):
        if city_id in manual:
            continue
        ascii_name, cc, _ = geonames[city_id]
        query = f"{ascii_name} {country_en.get(cc, cc)}"
        hits = pixabay_search(api_key, query, os.path.join(cache_dir, f"{city_id}.json"))
        hit = pick(hits, ascii_name)
        if hit is None:
            rows.pop(city_id, None)  # 전에는 있었는데 이번 규칙으로 빠졌다면 제거
            continue
        dest = os.path.join(images_dir, f"{city_id}.jpg")
        source_id = str(hit["id"])
        same_photo = city_id in existing and existing[city_id][3] == source_id
        if not fetch_image(image_urls(hit), dest, use_cache=same_photo):
            rows.pop(city_id, None)
            print(f"  이미지 다운로드 실패 {city_id} ({ascii_name})")
            continue
        rows[city_id] = [city_id, f"{OBJECT_KEY_PREFIX}/{city_id}.jpg", SOURCE_PIXABAY, source_id]
        found += 1
        if i % 100 == 0:
            print(f"  {i}/{len(targets)} 처리, 사진 {found}건, {time.time() - started:.0f}초", flush=True)
    print(f"  사진 확보 {found}건 / 대상 {len(targets)}개 ({100 * found // max(len(targets), 1)}%)")

    print("3/3 TSV 작성")
    ordered = [rows[k] for k in sorted(rows, key=int)]
    # 날짜만으로는 같은 날 다시 만든 더 큰 데이터셋이 같은 버전이 되어 로더가 건너뛴다. 행 수를 붙인다.
    version = args.version or "pixabay-%s-%d" % (datetime.date.today().strftime("%Y%m%d"), len(ordered))
    for row in ordered:
        for value in row:
            if "\t" in value or "\n" in value or not value.strip():
                sys.exit(f"오류: 탭/개행/빈 값이 있다: {row}")
    if not ordered:
        sys.exit("확보한 사진이 없어 기존 TSV를 유지합니다")
    write_tsv(OUT_TSV, version, ordered)
    print(f"  생성: {OUT_TSV} ({len(ordered)}건, version={version})")
    print("완료")


if __name__ == "__main__":
    main()
