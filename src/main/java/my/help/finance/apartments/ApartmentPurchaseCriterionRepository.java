package my.help.finance.apartments;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface ApartmentPurchaseCriterionRepository extends JpaRepository<ApartmentPurchaseCriterion, Long> {
    @Query("select criterion from ApartmentPurchaseCriterion criterion order by criterion.sortOrder asc nulls last, criterion.id asc")
    List<ApartmentPurchaseCriterion> findAllInDisplayOrder();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select criterion from ApartmentPurchaseCriterion criterion order by criterion.id asc")
    List<ApartmentPurchaseCriterion> findAllForUpdate();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ApartmentPurchaseCriterion> findForUpdateById(Long id);
}
