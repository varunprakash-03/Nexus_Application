alter table leave_requests add column request_key uuid;
alter table leave_requests add unique (employee, request_key);
