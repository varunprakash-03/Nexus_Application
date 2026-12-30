\set secret `cat /run/secrets/investigator`
CREATE ROLE cm_investigator LOGIN PASSWORD :'secret';
CREATE SCHEMA investigation_history AUTHORIZATION cm_investigator;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
