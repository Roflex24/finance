package my.help.finance.apartments;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface ApartmentQuestionRepository extends JpaRepository<ApartmentQuestion, Long> {
    @Query("select question from ApartmentQuestion question order by question.sortOrder asc nulls last, question.id asc")
    List<ApartmentQuestion> findAllInDisplayOrder();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select question from ApartmentQuestion question order by question.id asc")
    List<ApartmentQuestion> findAllForUpdate();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ApartmentQuestion> findForUpdateById(Long id);
}
