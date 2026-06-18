-- 库级隔离：每个服务一个 schema（同实例）。旧 nanyong 库保留不动。
CREATE DATABASE IF NOT EXISTS nanyong_user DEFAULT CHARSET utf8mb4;
CREATE DATABASE IF NOT EXISTS nanyong_id   DEFAULT CHARSET utf8mb4;
