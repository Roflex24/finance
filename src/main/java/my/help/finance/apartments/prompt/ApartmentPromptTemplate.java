package my.help.finance.apartments.prompt;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "apartment_prompt_templates")
public class ApartmentPromptTemplate {
    @Id
    @Column(name = "template_key", length = 32)
    private String id;

    @Column(name = "template_text", columnDefinition = "text", nullable = false)
    private String text;
}
