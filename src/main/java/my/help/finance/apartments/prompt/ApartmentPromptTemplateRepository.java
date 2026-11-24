package my.help.finance.apartments.prompt;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
class ApartmentPromptTemplateRepository {
    private static final String POSTGRES_UPSERT = """
            insert into apartment_prompt_templates (template_key, template_text) values (?, ?)
            on conflict (template_key) do update set template_text = excluded.template_text
            """;
    private static final String H2_UPSERT = """
            merge into apartment_prompt_templates (template_key, template_text) key (template_key) values (?, ?)
            """;

    private final JdbcTemplate jdbc;

    String findText(String id) {
        return jdbc.query("select template_text from apartment_prompt_templates where template_key = ?",
                result -> result.next() ? result.getString(1) : "", id);
    }

    void upsert(String id, String text) {
        jdbc.execute((ConnectionCallback<Integer>) connection -> {
            String sql = connection.getMetaData().getDatabaseProductName().equals("H2") ? H2_UPSERT : POSTGRES_UPSERT;
            try (var statement = connection.prepareStatement(sql)) {
                statement.setString(1, id);
                statement.setString(2, text);
                return statement.executeUpdate();
            }
        });
    }
}
