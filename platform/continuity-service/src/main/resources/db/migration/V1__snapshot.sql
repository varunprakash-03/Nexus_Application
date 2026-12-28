create table copies (
    id uuid primary key,
    revision integer not null check (revision > 0),
    filename text not null,
    owner_id text not null,
    content_type text not null,
    modified_at timestamptz not null,
    checksum text not null,
    body bytea not null check (octet_length(body) between 1 and 5242880)
);

create table sync_state (
    singleton boolean primary key default true check (singleton),
    checked_at timestamptz,
    sync_status text not null,
    skipped integer not null default 0
);
insert into sync_state(sync_status) values ('WAITING');
