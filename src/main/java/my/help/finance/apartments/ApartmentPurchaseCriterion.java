package my.help.finance.apartments;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "apartment_purchase_criteria")
@Getter
@Setter
public class ApartmentPurchaseCriterion {
    public static final int MAX_TEXT_LENGTH = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "criterion_text", nullable = false, length = MAX_TEXT_LENGTH)
    private String text;

    @Column(columnDefinition = "text")
    private String description;

    @JsonIgnore
    @Column(name = "sort_order")
    private Integer sortOrder;
}
