package dev.evidence.ai;

import org.springframework.beans.factory.annotation.Qualifier;

import org.smartmall.common.Json;

import java.time.*;
import java.util.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DocumentStore {
    private final JdbcTemplate db;
    private final Json json;

    public record Versioned<T>(T value, long revision, String owner) {
    }

    public DocumentStore(@Qualifier("auditJdbcTemplate") JdbcTemplate db, Json json) {
        this.db = db;
        this.json = json;
    }

    public void create(String ns, String id, String owner, Object value) {
        db.update("INSERT INTO ai_document(namespace,id,owner,payload,updated_at) VALUES(?,?,?,?,?)", ns, id, owner, json.write(value), OffsetDateTime.now(ZoneOffset.UTC));
    }

    public <T> Optional<Versioned<T>> get(String ns, String id, Class<T> type) {
        return db.query("SELECT payload,revision,owner FROM ai_document WHERE namespace=? AND id=?", (rs, n) -> new Versioned<>(json.read(rs.getString(1), type), rs.getLong(2), rs.getString(3)), ns, id).stream().findFirst();
    }

    public <T> T require(String ns, String id, Class<T> type) {
        return get(ns, id, type).orElseThrow(() -> new ApiException(404, "NOT_FOUND", "记录不存在")).value();
    }

    public boolean compareAndSet(String ns, String id, long revision, Object value) {
        return db.update("UPDATE ai_document SET payload=?,revision=revision+1,updated_at=? WHERE namespace=? AND id=? AND revision=?", json.write(value), OffsetDateTime.now(ZoneOffset.UTC), ns, id, revision) == 1;
    }

    public <T> List<T> list(String ns, String owner, Class<T> type, int limit) {
        if (owner == null)
            return db.query("SELECT payload FROM ai_document WHERE namespace=? ORDER BY updated_at DESC LIMIT ?", (rs, n) -> json.read(rs.getString(1), type), ns, limit);
        return db.query("SELECT payload FROM ai_document WHERE namespace=? AND owner=? ORDER BY updated_at DESC LIMIT ?", (rs, n) -> json.read(rs.getString(1), type), ns, owner, limit);
    }

    public void delete(String ns, String id) {
        db.update("DELETE FROM ai_document WHERE namespace=? AND id=?", ns, id);
    }

    public JdbcTemplate jdbc() {
        return db;
    }
}
