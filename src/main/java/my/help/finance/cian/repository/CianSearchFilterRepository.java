package my.help.finance.cian.repository;

import my.help.finance.cian.entity.CianSearchFilter;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface CianSearchFilterRepository extends JpaRepository<CianSearchFilter, Long> {
    List<CianSearchFilter> findAllByOrderByIdAsc();
}
