create table deferred_leave (
    id uuid primary key,
    actor text not null check (actor='employee'),
    starts date not null,
    ends date not null check (ends >= starts),
    reason text not null check (length(reason) between 1 and 300),
    status text not null default 'QUEUED' check (status in ('QUEUED','RETRY','SUBMITTED','REVIEW')),
    attempts integer not null default 0 check (attempts between 0 and 5),
    next_attempt timestamptz default now(),
    leave_id uuid,
    detail text not null default 'SAVED',
    created_at timestamptz not null default now(),
    check ((status='SUBMITTED') = (leave_id is not null))
);
create index deferred_due on deferred_leave(next_attempt) where next_attempt is not null;
create table leave_events (
    request_id uuid not null references deferred_leave(id),
    attempt integer not null,
    status text not null,
    detail text not null,
    recorded_at timestamptz not null default now(),
    primary key (request_id,attempt)
);
