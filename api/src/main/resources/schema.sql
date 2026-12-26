create table if not exists accounts (
  handle varchar(30) primary key,
  email varchar(254) unique,
  secret text,
  display_name text not null,
  bio text not null default '',
  avatar text not null default '',
  reviewer boolean not null default false,
  suspended_until bigint not null default 0,
  sanction text not null default '',
  reason text not null default '',
  deletion bigint not null default 0,
  deleted boolean not null default false,
  created bigint not null
);
create table if not exists admissions(email varchar(254) primary key);
create table if not exists proofs (
  token varchar(64) primary key, purpose text not null, email text not null,
  holder text not null, expires bigint not null
);
create index if not exists proofs_target on proofs(email,purpose);
create table if not exists devices (
  id varchar(36) primary key, handle varchar(30) references accounts,
  token varchar(64) unique not null, label text not null, last_used bigint not null,
  limited boolean not null
);
create index if not exists device_owner on devices(handle);
create table if not exists links (
  a varchar(30) references accounts, b varchar(30) references accounts,
  state text not null default 'none', actor text not null default '',
  changed bigint not null default 0, primary key(a,b)
);
create index if not exists other_links on links(b);
create table if not exists blocks (
  holder varchar(30) references accounts, peer varchar(30) references accounts,
  primary key(holder,peer)
);
create table if not exists rooms (
  id varchar(40) primary key, title text not null, description text not null,
  owner_id varchar(30) references accounts, successor text, closed bigint not null default 0
);
create table if not exists participants (
  room varchar(40) references rooms on delete cascade, member_id varchar(30) references accounts,
  since_id bigint not null, ended bigint, period_id bigint generated always as identity primary key
);
create index if not exists room_members on participants(room,ended);
create index if not exists active_rooms on participants(member_id,ended);
create table if not exists invitations (
  room varchar(40) references rooms on delete cascade, invited varchar(30) references accounts,
  inviter varchar(30) references accounts, expires bigint not null, primary key(room,invited)
);
create table if not exists posts (
  id bigint generated always as identity primary key, channel varchar(80) not null,
  author varchar(30) not null references accounts, request_id varchar(36) not null,
  body text not null, sent_at bigint not null, unique(channel,author,request_id)
);
create index if not exists channel_history on posts(channel,id);
create index if not exists sender_history on posts(author,sent_at);
create index if not exists timing_history on posts(sent_at);
create table if not exists positions (
  reader varchar(30) references accounts, channel varchar(80), seen bigint not null,
  primary key(reader,channel)
);
alter table positions add column if not exists pinned_at bigint not null default 0;
create table if not exists tickets (
  ref varchar(40) primary key, kind text not null, reporter varchar(30) references accounts,
  target text not null, category text not null, evidence text not null,
  severity text not null, stage text not null, assignee text, outcome text not null default '',
  opened bigint not null, due_at bigint not null, responded bigint, closed bigint,
  proposed_email text, escalated boolean not null default false
);
create table if not exists trail (
  at_ms bigint not null, actor text not null, activity text not null, subject text not null,
  auth boolean not null
);
create index if not exists audit_time on trail(at_ms);
