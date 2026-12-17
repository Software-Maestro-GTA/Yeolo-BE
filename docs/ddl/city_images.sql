-- 도시 대표 사진 메타데이터. 기존 PostgreSQL에서는 BE 교체 전에 적용한다.
-- Hibernate update는 컬럼 이름 변경을 인식하지 않으므로 기존 로컬 DB에도 동일하게 적용한다.
-- city_id로 도시와 국가를 조회한다. object_key는 버킷 내 경로만 담는다.
CREATE TABLE IF NOT EXISTS city_images (
    city_id    VARCHAR(32) PRIMARY KEY,
    object_key TEXT        NOT NULL,
    source     VARCHAR(16) NOT NULL,
    source_id  TEXT        NOT NULL
);

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = current_schema() AND table_name = 'city_images' AND column_name = 's3_key'
    ) THEN
        ALTER TABLE city_images RENAME COLUMN s3_key TO object_key;
    END IF;
END $$;
