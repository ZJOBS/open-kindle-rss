-- 阶段 5.2：批次条目快照补充内容来源标记，区分 READY 净化正文与安全摘要回退。
ALTER TABLE app.delivery_batch_item
    ADD COLUMN content_source varchar(16) NOT NULL DEFAULT 'SUMMARY';

ALTER TABLE app.delivery_batch_item
    ADD CONSTRAINT ck_delivery_batch_item_content_source
    CHECK (content_source IN ('FULL_TEXT', 'SUMMARY'));

COMMENT ON COLUMN app.delivery_batch_item.content_source IS '快照内容来源：FULL_TEXT 表示 READY 净化正文 HTML，SUMMARY 表示正文不可用时回退的安全摘要并带缺失正文语义。';
