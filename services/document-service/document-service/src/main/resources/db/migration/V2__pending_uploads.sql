create table pending_uploads (
    object_key text primary key,
    eligible_at timestamptz not null default (now() + interval '1 hour'),
    abandoned boolean not null default false
);

create index pending_uploads_due on pending_uploads (eligible_at);
