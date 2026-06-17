CREATE TABLE IF NOT EXISTS leaf_alloc (
    biz_tag     VARCHAR(64)  NOT NULL DEFAULT ''  COMMENT '业务标识',
    max_id      BIGINT       NOT NULL DEFAULT 0   COMMENT '当前已分配的最大 id',
    step        INT          NOT NULL             COMMENT '号段步长',
    description VARCHAR(256)          DEFAULT NULL COMMENT '说明',
    update_time TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (biz_tag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO leaf_alloc (biz_tag, max_id, step, description)
VALUES ('content', 0, 1000, '内容 id'),
       ('comment', 0, 1000, '评论 id')
ON DUPLICATE KEY UPDATE biz_tag = biz_tag;
