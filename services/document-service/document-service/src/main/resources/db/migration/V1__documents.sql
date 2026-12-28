create table documents (
    id uuid primary key,
    owner_id text not null,
    classification text not null check (classification = 'PUBLIC'),
    access_count bigint not null check (access_count >= 0),
    created_at timestamptz not null,
    updated_at timestamptz not null
);

create table document_versions (
    id uuid primary key,
    document_id uuid not null references documents(id),
    revision integer not null check (revision > 0),
    filename text not null,
    object_key text not null unique,
    content_type text not null,
    size_bytes bigint not null check (size_bytes between 1 and 5242880),
    checksum text not null check (checksum ~ '^[0-9a-f]{64}$'),
    created_at timestamptz not null,
    unique(document_id, revision)
);
