-- 阶段 5.3：记录生成的 EPUB 产物大小、生成器版本与模板版本，便于审计、下载校验与可重现构建。
ALTER TABLE app.delivery_batch
    ADD COLUMN epub_size_bytes bigint,
    ADD COLUMN epub_generator_version varchar(64),
    ADD COLUMN epub_template_version varchar(64);

ALTER TABLE app.delivery_batch
    ADD CONSTRAINT ck_delivery_batch_epub_size
        CHECK (epub_size_bytes IS NULL OR epub_size_bytes > 0);

COMMENT ON COLUMN app.delivery_batch.epub_size_bytes IS '生成 EPUB 产物的字节大小；尚未构建或构建失败时为空';
COMMENT ON COLUMN app.delivery_batch.epub_generator_version IS '生成 EPUB 的生成器版本；尚未构建时为空';
COMMENT ON COLUMN app.delivery_batch.epub_template_version IS '生成 EPUB 使用的模板版本；尚未构建时为空';
