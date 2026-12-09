-- GTID 자동 위치로 원본에 붙는다. 원본이 아직 준비 중이면 복제 IO 스레드가 알아서 재접속한다.
CREATE DATABASE IF NOT EXISTS ticketing;
CREATE USER IF NOT EXISTS 'ticketing'@'%' IDENTIFIED BY 'ticketing';
GRANT SELECT ON ticketing.* TO 'ticketing'@'%';
CHANGE REPLICATION SOURCE TO
    SOURCE_HOST = 'mysql',
    SOURCE_USER = 'repl',
    SOURCE_PASSWORD = 'repl',
    SOURCE_AUTO_POSITION = 1,
    GET_SOURCE_PUBLIC_KEY = 1;
START REPLICA;
-- 초기화가 끝난 뒤 읽기 전용으로 잠근다 (복제 스레드 외에는 root 도 쓰지 못함). PERSIST 라 재시작 후에도 유지.
SET PERSIST super_read_only = ON;
