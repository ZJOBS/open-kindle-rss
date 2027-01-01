-- 正文图片与批次图片快照。
-- 图片仅在正文抓取阶段经受限抓取、类型/大小/像素/数量校验并重新编码后写入；
-- 批次创建时复制为不可变快照，EPUB 生成只读取快照、不访问网络。
-- 外键保持默认 NO ACTION，删除顺序由应用层显式控制，不使用数据库级联删除。

CREATE TABLE app.article_image (
    feed_entry_id uuid NOT NULL REFERENCES app.feed_entry (id),
    image_ordinal integer NOT NULL,
    source_url text NOT NULL,
    content_hash char(64) NOT NULL,
    media_type varchar(32) NOT NULL,
    width integer NOT NULL,
    height integer NOT NULL,
    size_bytes integer NOT NULL,
    payload bytea NOT NULL,
    created_at timestamptz NOT NULL,
    PRIMARY KEY (feed_entry_id, image_ordinal),
    CONSTRAINT uq_article_image_source_url UNIQUE (feed_entry_id, source_url),
    CONSTRAINT ck_article_image_ordinal CHECK (image_ordinal >= 0),
    CONSTRAINT ck_article_image_source_url_not_blank CHECK (length(btrim(source_url)) > 0),
    CONSTRAINT ck_article_image_content_hash CHECK (content_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_article_image_media_type CHECK (media_type IN ('image/jpeg', 'image/png')),
    CONSTRAINT ck_article_image_dimensions CHECK (width > 0 AND height > 0),
    CONSTRAINT ck_article_image_size CHECK (size_bytes > 0 AND octet_length(payload) = size_bytes)
);

CREATE INDEX idx_article_image_entry_ordinal
    ON app.article_image (feed_entry_id, image_ordinal);

CREATE TABLE app.delivery_batch_item_image (
    batch_id uuid NOT NULL,
    feed_entry_id uuid NOT NULL,
    image_ordinal integer NOT NULL,
    source_url text NOT NULL,
    content_hash char(64) NOT NULL,
    media_type varchar(32) NOT NULL,
    width integer NOT NULL,
    height integer NOT NULL,
    size_bytes integer NOT NULL,
    payload bytea NOT NULL,
    created_at timestamptz NOT NULL,
    PRIMARY KEY (batch_id, feed_entry_id, image_ordinal),
    CONSTRAINT fk_delivery_batch_item_image_item
        FOREIGN KEY (batch_id, feed_entry_id)
        REFERENCES app.delivery_batch_item (batch_id, feed_entry_id),
    CONSTRAINT uq_delivery_batch_item_image_source_url
        UNIQUE (batch_id, feed_entry_id, source_url),
    CONSTRAINT ck_delivery_batch_item_image_ordinal CHECK (image_ordinal >= 0),
    CONSTRAINT ck_delivery_batch_item_image_source_url_not_blank
        CHECK (length(btrim(source_url)) > 0),
    CONSTRAINT ck_delivery_batch_item_image_content_hash
        CHECK (content_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_delivery_batch_item_image_media_type
        CHECK (media_type IN ('image/jpeg', 'image/png')),
    CONSTRAINT ck_delivery_batch_item_image_dimensions
        CHECK (width > 0 AND height > 0),
    CONSTRAINT ck_delivery_batch_item_image_size
        CHECK (size_bytes > 0 AND octet_length(payload) = size_bytes)
);

CREATE INDEX idx_delivery_batch_item_image_batch
    ON app.delivery_batch_item_image (batch_id, feed_entry_id, image_ordinal);

COMMENT ON TABLE app.article_image IS '正文抓取阶段通过安全校验并重新编码后的图片，按条目保存不可变内容哈希与字节';
COMMENT ON COLUMN app.article_image.feed_entry_id IS '所属 Feed 条目主键，NO ACTION 外键';
COMMENT ON COLUMN app.article_image.image_ordinal IS '条目内图片顺序号，从 0 开始';
COMMENT ON COLUMN app.article_image.source_url IS '净化正文中引用的原始图片绝对 HTTP(S) 地址';
COMMENT ON COLUMN app.article_image.content_hash IS '重新编码后图片字节的 SHA-256 十六进制小写哈希';
COMMENT ON COLUMN app.article_image.media_type IS '安全图片 MIME，仅 image/jpeg 或 image/png';
COMMENT ON COLUMN app.article_image.width IS '重新编码后图片像素宽度';
COMMENT ON COLUMN app.article_image.height IS '重新编码后图片像素高度';
COMMENT ON COLUMN app.article_image.size_bytes IS '重新编码后图片字节数，与 payload 长度一致';
COMMENT ON COLUMN app.article_image.payload IS '重新编码后的图片字节（去除原始元数据）';
COMMENT ON COLUMN app.article_image.created_at IS '图片入库时间（UTC）';

COMMENT ON TABLE app.delivery_batch_item_image IS '投递批次条目的不可变图片快照，EPUB 生成只读本表、不访问网络';
COMMENT ON COLUMN app.delivery_batch_item_image.batch_id IS '所属投递批次主键，与 feed_entry_id 共同组成条目外键';
COMMENT ON COLUMN app.delivery_batch_item_image.feed_entry_id IS '批次条目对应的源条目主键';
COMMENT ON COLUMN app.delivery_batch_item_image.image_ordinal IS '批次条目内图片顺序号，从 0 开始';
COMMENT ON COLUMN app.delivery_batch_item_image.source_url IS '快照正文引用的原始图片绝对 HTTP(S) 地址';
COMMENT ON COLUMN app.delivery_batch_item_image.content_hash IS '快照图片字节的 SHA-256 十六进制小写哈希，用于资源命名与去重';
COMMENT ON COLUMN app.delivery_batch_item_image.media_type IS '快照图片 MIME，仅 image/jpeg 或 image/png';
COMMENT ON COLUMN app.delivery_batch_item_image.width IS '快照图片像素宽度';
COMMENT ON COLUMN app.delivery_batch_item_image.height IS '快照图片像素高度';
COMMENT ON COLUMN app.delivery_batch_item_image.size_bytes IS '快照图片字节数，与 payload 长度一致';
COMMENT ON COLUMN app.delivery_batch_item_image.payload IS '快照图片不可变字节，不随源正文重试或清理改变';
COMMENT ON COLUMN app.delivery_batch_item_image.created_at IS '快照写入时间（UTC）';
