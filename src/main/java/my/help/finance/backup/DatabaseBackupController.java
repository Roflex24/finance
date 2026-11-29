package my.help.finance.backup;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;

@Hidden
@RestController
class DatabaseBackupController {
    private final DatabaseBackupConnector connector;
    private final DatabaseSnapshot snapshot;

    DatabaseBackupController(DatabaseBackupConnector connector, DatabaseSnapshot snapshot) {
        this.connector = connector;
        this.snapshot = snapshot;
    }

    @GetMapping("/internal/backup/database")
    void backup(HttpServletRequest request, HttpServletResponse response) throws IOException, SQLException {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (request.getLocalPort() != connector.localPort()) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }

        Path dump = Files.createTempFile("database-backup-", ".json");
        try {
            snapshot.writeTo(dump);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setContentLengthLong(Files.size(dump));
            Files.copy(dump, response.getOutputStream());
        } finally {
            Files.deleteIfExists(dump);
        }
    }
}
