-- 복제 전용 계정 (복제본이 이 계정으로 원본의 binlog 를 읽어 간다)
CREATE USER IF NOT EXISTS 'repl'@'%' IDENTIFIED BY 'repl';
GRANT REPLICATION SLAVE ON *.* TO 'repl'@'%';
