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
alter table accounts add column if not exists status text not null default '';
create table if not exists calendar_events (
  id varchar(36) primary key,
  organizer varchar(30) not null references accounts on delete cascade,
  kind varchar(10) not null check (kind in ('meeting','activity','leave','holiday')),
  title text not null, description text not null, location text not null,
  starts_at bigint not null, ends_at bigint not null check (ends_at>starts_at),
  alert_minutes integer not null check (alert_minutes between 0 and 1440)
);
create index if not exists calendar_organizer on calendar_events(organizer);
create index if not exists calendar_times on calendar_events(starts_at,ends_at);
create table if not exists calendar_participants (
  event_id varchar(36) references calendar_events on delete cascade,
  handle varchar(30) references accounts on delete cascade,
  response varchar(8) not null check (response in ('pending','accepted','ignored','rejected')),
  primary key(event_id,handle)
);
create index if not exists calendar_by_user on calendar_participants(handle,response,event_id);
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
alter table rooms add column if not exists visibility varchar(7) not null default 'private';
alter table rooms add column if not exists avatar text not null default '';
alter table rooms add column if not exists share_key varchar(64);
create unique index if not exists room_share_keys on rooms(share_key);
create table if not exists join_requests (
  room varchar(40) references rooms on delete cascade, applicant varchar(30) references accounts,
  requested_at bigint not null, primary key(room,applicant)
);
create table if not exists participants (
  room varchar(40) references rooms on delete cascade, member_id varchar(30) references accounts,
  since_id bigint not null, ended bigint, period_id bigint generated always as identity primary key
);
alter table participants add column if not exists is_admin boolean not null default false;
alter table participants add column if not exists muted boolean not null default false;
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
alter table posts add column if not exists edited_at bigint not null default 0;
alter table posts add column if not exists recalled boolean not null default false;
alter table posts add column if not exists reply_id bigint;
alter table posts add column if not exists forwarded boolean not null default false;
alter table posts add column if not exists emoji_color varchar(7);
-- Keep the reference after cancellation so the chat can display a cancelled card.
alter table posts add column if not exists meeting_id varchar(36);
create table if not exists post_mentions (
  post_id bigint references posts on delete cascade,
  period_id bigint references participants(period_id) on delete cascade,
  primary key(post_id,period_id)
);
create index if not exists mentions_by_membership on post_mentions(period_id,post_id);
create table if not exists custom_emoji (
  id bigint generated always as identity primary key,
  owner_id varchar(30) not null references accounts on delete cascade,
  emoji text not null, color varchar(7) not null
);
create index if not exists custom_emoji_owner on custom_emoji(owner_id,id);
create table if not exists reactions (
  id bigint generated always as identity primary key,
  post_id bigint not null references posts on delete cascade,
  actor varchar(30) not null references accounts on delete cascade,
  emoji text not null, color varchar(7)
);
create index if not exists reaction_post_actor on reactions(post_id,actor);
create index if not exists reaction_actor on reactions(actor);
create table if not exists message_marks (
  reader varchar(30) references accounts, post_id bigint references posts on delete cascade,
  hidden boolean not null default false, pinned boolean not null default false,
  primary key(reader,post_id)
);
create table if not exists attachments (
  id varchar(36) primary key, post_id bigint not null references posts on delete cascade,
  name text not null, media_type text not null, size_bytes bigint not null, content text not null
);
create index if not exists post_attachments on attachments(post_id);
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

create sequence if not exists notification_app_seq start with 1;
create table if not exists notification_apps (
  id varchar(36) primary key, name text not null, token_hash varchar(64) unique
);
-- The encrypted one-time password is cleared once the broker accepts the configuration.
create table if not exists notification_publishers (
  app varchar(36) primary key references notification_apps on delete cascade,
  id varchar(36) not null unique,
  secret text,
  retry_at bigint
);
create index if not exists notification_publisher_due on notification_publishers(retry_at);
create table if not exists notification_maintainers (
  app varchar(36) references notification_apps on delete cascade,
  handle varchar(30) references accounts on delete cascade,
  primary key(app,handle)
);
create index if not exists notification_by_maintainer on notification_maintainers(handle);
create table if not exists notification_channels (
  id varchar(38) primary key, app varchar(36) not null references notification_apps,
  name text not null, description text not null, avatar text not null
);
alter table notification_channels add column if not exists revision bigint not null default 0;
create table if not exists notification_templates (
  id varchar(36) primary key, channel varchar(38) not null references notification_channels,
  name text not null, layout text not null
);
create table if not exists notification_threads (
  channel varchar(38) references notification_channels,
  recipient varchar(30) references accounts on delete cascade,
  seen bigint not null default 0, muted boolean not null default false, pinned_at bigint not null default 0,
  primary key(channel,recipient)
);
create index if not exists notification_inbox on notification_threads(recipient);
create table if not exists notifications (
  id bigint generated always as identity primary key, app varchar(36) not null references notification_apps,
  event_id varchar(128) not null, fingerprint varchar(64) not null, channel varchar(38) not null,
  recipient varchar(30) not null, snapshot text not null, sent bigint not null,
  unique(app,event_id), foreign key(channel,recipient) references notification_threads on delete cascade
);
create index if not exists notification_history on notifications(channel,recipient,id);
-- A batch shares one public event ID. Keep the existing per-delivery key for older databases.
alter table notifications add column if not exists batch_event_id varchar(128);
create unique index if not exists notification_batch_recipient on notifications(app,batch_event_id,recipient);
