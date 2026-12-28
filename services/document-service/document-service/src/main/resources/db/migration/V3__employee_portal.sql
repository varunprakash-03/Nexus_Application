create table employees (
    username text primary key,
    full_name text not null,
    department text not null,
    title text not null,
    manager text references employees(username),
    role text not null check (role in ('EMPLOYEE','MANAGER'))
);
insert into employees values
    ('manager','Sam Rivera','Operations','Operations Manager',null,'MANAGER'),
    ('employee','Maya Chen','Operations','Operations Analyst','manager','EMPLOYEE');

alter table documents drop constraint documents_classification_check;
alter table documents add check (classification in ('PUBLIC','PRIVATE'));
update documents set owner_id='employee' where owner_id='demo-employee';
alter table documents add foreign key (owner_id) references employees(username);

create table upload_requests (
    actor text references employees(username),
    request_id uuid,
    fingerprint text not null,
    object_key text not null unique,
    lease_until timestamptz not null default now() + interval '2 minutes',
    version_id uuid references document_versions(id),
    primary key(actor, request_id)
);

create table leave_requests (
    id uuid primary key,
    employee text not null references employees(username),
    starts date not null,
    ends date not null,
    reason text not null check (length(reason) between 1 and 300),
    status text not null default 'PENDING' check (status in ('PENDING','APPROVED','REJECTED')),
    decided_by text references employees(username),
    decided_at timestamptz,
    created_at timestamptz not null default now(),
    check (ends >= starts),
    check (employee <> decided_by)
);
create index leave_by_employee on leave_requests(employee, starts, ends);
