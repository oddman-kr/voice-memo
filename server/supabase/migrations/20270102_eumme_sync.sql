-- 음메 연동: PC·폰 맞추기, 첨부, 사람 연결. 모두 eumme 스키마 안에만 있고, eumme-sync 함수만 읽고 써요.
create table if not exists eumme.acct(
  id uuid primary key default gen_random_uuid(), name text not null default '', chan text not null unique,
  seq bigint not null default 0, created timestamptz not null default now(), seen timestamptz not null default now());
create table if not exists eumme.dev(
  id uuid primary key default gen_random_uuid(), acct uuid not null references eumme.acct on delete cascade,
  token_hash text not null unique, kind text not null, label text not null default '',
  created timestamptz not null default now(), seen timestamptz not null default now());
create index if not exists dev_acct on eumme.dev(acct);
create table if not exists eumme.pair(
  code_hash text primary key, acct uuid not null references eumme.acct on delete cascade, expires timestamptz not null);
create index if not exists pair_acct on eumme.pair(acct);
create table if not exists eumme.rec(
  acct uuid not null references eumme.acct on delete cascade, id uuid not null, type text not null,
  data jsonb not null default '{}', seq bigint not null, deleted boolean not null default false,
  updated timestamptz not null default now(), primary key(acct, id));
create index if not exists rec_seq on eumme.rec(acct, seq);
create table if not exists eumme.friend(
  acct uuid not null references eumme.acct on delete cascade, peer uuid not null references eumme.acct on delete cascade,
  nick text not null, rel text not null default '', allow_todo boolean not null default true, allow_alarm boolean not null default false,
  created timestamptz not null default now(), primary key(acct, peer));
create index if not exists friend_peer on eumme.friend(peer);
create table if not exists eumme.invite(
  code_hash text primary key, acct uuid not null references eumme.acct on delete cascade, nick text not null default '',
  rel text not null default '', allow_todo boolean not null default true, allow_alarm boolean not null default true, expires timestamptz not null);
create index if not exists invite_acct on eumme.invite(acct);
create sequence if not exists eumme.post_seq;
create table if not exists eumme.post(
  id uuid primary key, src uuid not null references eumme.acct on delete cascade, dst uuid not null references eumme.acct on delete cascade,
  kind text not null, data jsonb not null, state text not null default 'sent', touched bigint not null default nextval('eumme.post_seq'),
  created timestamptz not null default now());
create index if not exists post_src on eumme.post(src, touched);
create index if not exists post_dst on eumme.post(dst, touched);
create table if not exists eumme.hit(k text not null, at timestamptz not null default now());
create index if not exists hit_k on eumme.hit(k, at);
do $$ declare t text; begin
  foreach t in array array['acct','dev','pair','rec','friend','invite','post','hit'] loop
    execute format('alter table eumme.%I enable row level security', t);
    execute format('revoke all on eumme.%I from anon, authenticated', t);
  end loop;
end $$;
insert into storage.buckets(id, name, public, file_size_limit) values('eumme', 'eumme', false, 52428800) on conflict (id) do nothing;
