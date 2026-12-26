create table if not exists profiles (
  handle varchar(30) primary key,
  display_name varchar(80) not null
);
create table if not exists pairs (
  a varchar(30) references profiles(handle),
  b varchar(30) references profiles(handle),
  status varchar(16) not null default 'none',
  actor varchar(30),
  changed_at bigint not null default 0,
  primary key(a, b),
  check (a < b)
);
create table if not exists messages (
  id bigint generated always as identity primary key,
  a varchar(30) not null,
  b varchar(30) not null,
  author varchar(30) not null references profiles(handle),
  request_id uuid not null,
  body clob not null,
  sent_at bigint not null,
  foreign key(a,b) references pairs(a,b),
  unique (a, b, author, request_id),
  check (author in (a,b))
);
create index if not exists thread_history on messages(a,b,id);
create table if not exists read_positions (
  reader varchar(30) references profiles(handle),
  peer varchar(30) references profiles(handle),
  seen bigint not null default 0,
  primary key (reader,peer)
);
