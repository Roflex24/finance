package my.help.finance.sandbox;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
class AssetSandboxPlanRepository {
    private static final int WORKSPACE_ID = 1;
    private final JdbcTemplate jdbc;

    Snapshot find() {
        return jdbc.query("""
                select revision, state_json from asset_sandbox_plan_workspace where workspace_id = ?
                """, result -> result.next() ? new Snapshot(result.getLong(1), result.getString(2)) : null, WORKSPACE_ID);
    }

    boolean save(long expectedRevision, String stateJson) {
        if (expectedRevision == 0) {
            try {
                return jdbc.update("""
                        insert into asset_sandbox_plan_workspace (workspace_id, revision, state_json)
                        values (?, 1, ?)
                        """, WORKSPACE_ID, stateJson) == 1;
            } catch (DuplicateKeyException ignored) {
                return false;
            }
        }

        return jdbc.update("""
                update asset_sandbox_plan_workspace
                set revision = revision + 1, state_json = ?
                where workspace_id = ? and revision = ?
                """, stateJson, WORKSPACE_ID, expectedRevision) == 1;
    }

    record Snapshot(long revision, String stateJson) {}
}
