package com.chaosmind.document;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
class EmployeeService {
    record Profile(String username, String fullName, String department, String title, String manager, String role) {}
    private final JdbcTemplate db;

    EmployeeService(JdbcTemplate db) {
        this.db = db;
    }

    static String actor() {
        return SecurityContextHolder.getContext().getAuthentication().getName();
    }

    Profile current() {
        return db.queryForObject("select * from employees where username=?", (rs, n) ->
                new Profile(rs.getString("username"), rs.getString("full_name"), rs.getString("department"),
                        rs.getString("title"), rs.getString("manager"), rs.getString("role")), actor());
    }
}
