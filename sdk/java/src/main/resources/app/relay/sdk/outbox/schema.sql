create table if not exists relay_notification_outbox (
  application_id varchar(128) not null,
  event_id varchar(128) not null,
  payload text not null,
  state varchar(16) not null,
  attempts integer not null default 0,
  cycle_attempts integer not null default 0,
  created_at bigint not null,
  updated_at bigint not null,
  available_at bigint,
  retry_until bigint,
  lease_id varchar(36),
  last_failure_at bigint,
  last_error varchar(128),
  last_status integer,
  result_json text,
  primary key (application_id, event_id)
);
alter table relay_notification_outbox add column if not exists destination varchar(64) not null default 'http';
create index if not exists relay_outbox_due on relay_notification_outbox(application_id, available_at, event_id);
create index if not exists relay_outbox_status on relay_notification_outbox(application_id, state, updated_at);
