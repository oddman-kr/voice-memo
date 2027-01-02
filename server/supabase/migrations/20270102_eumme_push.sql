-- 닫힌 앱을 깨우는 주소(FCM 토큰)와 마지막으로 깨운 때
alter table eumme.dev add column if not exists push text, add column if not exists pushed timestamptz;
create index if not exists dev_push on eumme.dev(push) where push is not null;
