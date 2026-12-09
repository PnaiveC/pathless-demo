package pathless;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class GenerationStore {
    private static final TypeReference<Map<String, Object>> OBJECT = new TypeReference<>() {};
    private final JdbcClient db;
    private final ObjectMapper json;

    GenerationStore(JdbcClient db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    record Request(String fingerprint, String jobId) {}

    record Job(String id, String operation, String subjectId, String subjectVersion, String fingerprint,
               String status, String phase, String error, int attempts, String lease, String updatedAt,
               Map<String, Object> input, Map<String, Object> result) {
        Map<String, Object> view(boolean detail) {
            var data = new LinkedHashMap<String, Object>();
            data.put("id", id);
            data.put("operation", operation);
            data.put("subjectId", subjectId);
            data.put("status", status);
            data.put("phase", phase);
            data.put("error", error);
            data.put("attempts", attempts);
            data.put("updatedAt", updatedAt);
            if (detail) {
                data.put("input", input);
                if (result != null && status.equals("succeeded")) data.put("result", result);
            }
            return data;
        }

        boolean running(String token) {
            return status.equals("running") && token.equals(lease);
        }
    }

    Optional<Request> request(String key) {
        return db.sql("SELECT fingerprint, job_id FROM generation_request WHERE idempotency_key = :key")
            .param("key", key).query((row, index) -> new Request(row.getString(1), row.getString(2))).optional();
    }

    void remember(String key, String fingerprint, String id) {
        db.sql("INSERT INTO generation_request VALUES (:key, :fingerprint, :id)")
            .param("key", key).param("fingerprint", fingerprint).param("id", id).update();
    }

    void insert(String id, String operation, String subject, String version, String fingerprint, Map<String, Object> input) {
        db.sql("""
            INSERT INTO generation_job (id, operation, subject_id, subject_version, fingerprint, input, status)
            VALUES (:id, :operation, :subject, :version, :fingerprint, CAST(:input AS jsonb), 'queued')
            """).param("id", id).param("operation", operation).param("subject", subject).param("version", version)
            .param("fingerprint", fingerprint).param("input", encode(input)).update();
    }

    Optional<Job> find(String id) {
        return db.sql("SELECT * FROM generation_job WHERE id = :id")
            .param("id", id).query(this::job).optional();
    }

    Optional<Job> lock(String id) {
        return db.sql("SELECT * FROM generation_job WHERE id = :id FOR UPDATE")
            .param("id", id).query(this::job).optional();
    }

    Optional<Job> existing(String fingerprint) {
        return db.sql("""
            SELECT * FROM generation_job
            WHERE fingerprint = :fingerprint AND status IN ('queued', 'running', 'succeeded')
            """).param("fingerprint", fingerprint).query(this::job).optional();
    }

    Optional<Job> previous(String fingerprint) {
        return db.sql("""
            SELECT * FROM generation_job WHERE fingerprint = :fingerprint
            ORDER BY (status IN ('queued', 'running', 'succeeded')) DESC, created_at DESC LIMIT 1
            """).param("fingerprint", fingerprint).query(this::job).optional();
    }

    List<Job> recent() {
        return db.sql("""
            SELECT id, operation, subject_id, subject_version, fingerprint, status, phase, error, attempts, lease_token,
                updated_at, jsonb_build_object('idea', left(input->>'idea', 100), 'goalId', input->>'goalId') AS input,
                NULL::jsonb AS result
            FROM generation_job ORDER BY (status IN ('queued', 'running')) DESC, updated_at DESC LIMIT 50
            """).query(this::job).list();
    }

    Optional<Job> claim(String token) {
        return db.sql("""
            WITH candidate AS (
                SELECT pending.id FROM generation_job AS pending
                WHERE pending.status = 'queued' AND NOT EXISTS (
                    SELECT 1 FROM generation_job AS earlier
                    WHERE earlier.subject_id = pending.subject_id AND earlier.operation = pending.operation
                      AND (earlier.status = 'running' OR (earlier.status = 'queued'
                        AND (earlier.created_at, earlier.id) < (pending.created_at, pending.id)))
                )
                ORDER BY pending.created_at, pending.id
                LIMIT 1 FOR UPDATE SKIP LOCKED
            )
            UPDATE generation_job AS job
            SET status = 'running', phase = '', attempts = attempts + 1,
                lease_token = :token, lease_until = now() + INTERVAL '2 minutes', updated_at = now()
            FROM candidate WHERE job.id = candidate.id RETURNING job.*
            """).param("token", token).query(this::job).optional();
    }

    void expire() {
        db.sql("""
            UPDATE generation_job
            SET status = 'failed', phase = '', error = '上一次生成中断，模型处理结果未知，可手动重试',
                lease_token = NULL, lease_until = NULL, updated_at = now()
            WHERE status = 'running' AND lease_until < now()
            """).update();
    }

    void prune() {
        db.sql("""
            DELETE FROM generation_job WHERE status NOT IN ('queued', 'running') AND updated_at < now() - INTERVAL '30 days'
            """).update();
    }

    void phase(Job job, String phase) {
        db.sql("""
            UPDATE generation_job SET phase = :phase, updated_at = now()
            WHERE id = :id AND status = 'running' AND lease_token = :token
            """).param("phase", phase).param("id", job.id()).param("token", job.lease()).update();
    }

    void finish(String id, String status, String error, Map<String, Object> result) {
        db.sql("""
            UPDATE generation_job
            SET status = :status, result = CAST(:result AS jsonb), phase = '', error = :error,
                lease_token = NULL, lease_until = NULL, updated_at = now()
            WHERE id = :id
            """).param("id", id).param("status", status).param("error", error)
            .param("result", result == null ? null : encode(result)).update();
    }

    private Job job(ResultSet row, int index) throws SQLException {
        String result = row.getString("result");
        return new Job(row.getString("id"), row.getString("operation"), row.getString("subject_id"),
            row.getString("subject_version"), row.getString("fingerprint"), row.getString("status"),
            row.getString("phase"), row.getString("error"), row.getInt("attempts"), row.getString("lease_token"),
            row.getTimestamp("updated_at").toInstant().toString(), decode(row.getString("input")),
            result == null ? null : decode(result));
    }

    private String encode(Map<String, Object> value) {
        try { return json.writeValueAsString(value); }
        catch (JacksonException error) { throw new IllegalStateException(error); }
    }

    private Map<String, Object> decode(String value) {
        try { return json.readValue(value, OBJECT); }
        catch (JacksonException error) { throw new IllegalStateException(error); }
    }
}
