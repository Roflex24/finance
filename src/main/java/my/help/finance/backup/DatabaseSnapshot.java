package my.help.finance.backup;

import org.springframework.stereotype.Component;
import tools.jackson.core.JsonEncoding;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

@Component
class DatabaseSnapshot {
    private static final int QUERY_TIMEOUT_SECONDS = 120;
    private static final int FETCH_SIZE = 1000;
    private static final String TABLES_SQL = """
            SELECT namespace.nspname, relation.relname
            FROM pg_catalog.pg_class AS relation
            JOIN pg_catalog.pg_namespace AS namespace ON namespace.oid = relation.relnamespace
            WHERE relation.relkind IN ('r', 'p')
              AND namespace.nspname !~ '^pg_'
              AND namespace.nspname <> 'information_schema'
              AND lower(relation.relname) NOT IN ('databasechangelog', 'databasechangeloglock')
            ORDER BY namespace.nspname, relation.relname
            """;

    private final DataSource dataSource;
    private final JsonMapper jsonMapper;

    DatabaseSnapshot(DataSource dataSource, JsonMapper jsonMapper) {
        this.dataSource = dataSource;
        this.jsonMapper = jsonMapper;
    }

    void writeTo(Path target) throws SQLException {
        try (var connection = dataSource.getConnection()) {
            connection.setReadOnly(true);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setAutoCommit(false);
            try (var json = jsonMapper.createGenerator(target, JsonEncoding.UTF8)) {
                json.writeStartObject();
                json.writeArrayPropertyStart("tables");
                for (var table : listTables(connection)) {
                    writeTable(connection, json, table);
                }
                json.writeEndArray();
                json.writeEndObject();
            }
            connection.commit();
        }
    }

    private List<Table> listTables(Connection connection) throws SQLException {
        List<Table> tables = new ArrayList<>();
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
            try (var rows = statement.executeQuery(TABLES_SQL)) {
                while (rows.next()) {
                    tables.add(new Table(rows.getString(1), rows.getString(2)));
                }
            }
        }
        return tables;
    }

    private void writeTable(Connection connection, JsonGenerator json, Table table) throws SQLException {
        json.writeStartObject();
        json.writeStringProperty("schema", table.schema());
        json.writeStringProperty("name", table.name());
        json.writeArrayPropertyStart("rows");
        // ONLY exports each inherited or partitioned row from its physical table once.
        String sql = "SELECT pg_catalog.row_to_json(backup_row)::text FROM ONLY "
                + quoteIdentifier(table.schema()) + "." + quoteIdentifier(table.name()) + " AS backup_row";
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
            statement.setFetchSize(FETCH_SIZE);
            try (var rows = statement.executeQuery(sql)) {
                while (rows.next()) {
                    json.writeRawValue(rows.getString(1));
                }
            }
        }
        json.writeEndArray();
        json.writeEndObject();
    }

    private String quoteIdentifier(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }

    private record Table(String schema, String name) {
    }
}
