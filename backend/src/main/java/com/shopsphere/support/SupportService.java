package com.shopsphere.support;

import com.shopsphere.exception.ApiException;
import com.shopsphere.user.User;
import com.shopsphere.user.UserRepository;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SupportService {
    private final JdbcTemplate jdbc;
    private final UserRepository users;

    public SupportService(JdbcTemplate jdbc, UserRepository users) {
        this.jdbc = jdbc;
        this.users = users;
    }

    @Transactional
    public Map<String, Object> create(String email, String subject, String message) {
        User user = users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO support_tickets (id, user_id, subject, message, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'OPEN', ?, ?)
                """, id, user.getId(), subject.trim(), message.trim(),
                Timestamp.from(Instant.now()), Timestamp.from(Instant.now()));
        return findTicket(id);
    }

    public List<Map<String, Object>> mine(String email) {
        User user = users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));
        return jdbc.queryForList("""
                SELECT id, subject, message, status, admin_reply, created_at, updated_at
                FROM support_tickets
                WHERE user_id = ?
                ORDER BY created_at DESC
                """, user.getId());
    }

    public List<Map<String, Object>> all() {
        return jdbc.queryForList("""
                SELECT t.id, t.subject, t.message, t.status, t.admin_reply, t.created_at, t.updated_at,
                       u.first_name, u.last_name, u.email
                FROM support_tickets t
                JOIN users u ON u.id = t.user_id
                ORDER BY t.created_at DESC
                """);
    }

    @Transactional
    public Map<String, Object> update(UUID id, String status, String reply) {
        if (!List.of("OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED").contains(status)) {
            throw new ApiException("Invalid support ticket status", HttpStatus.BAD_REQUEST);
        }
        int updated = jdbc.update("""
                UPDATE support_tickets
                SET status = ?, admin_reply = ?, updated_at = ?
                WHERE id = ?
                """, status, reply == null ? null : reply.trim(), Timestamp.from(Instant.now()), id);
        if (updated == 0) {
            throw new ApiException("Support ticket not found", HttpStatus.NOT_FOUND);
        }
        return findTicket(id);
    }

    private Map<String, Object> findTicket(UUID id) {
        return jdbc.queryForMap("""
                SELECT id, subject, message, status, admin_reply, created_at, updated_at
                FROM support_tickets WHERE id = ?
                """, id);
    }
}
