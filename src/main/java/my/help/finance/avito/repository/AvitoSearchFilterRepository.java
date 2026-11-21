package my.help.finance.avito.repository;

import my.help.finance.avito.entity.AvitoSearchFilter;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface AvitoSearchFilterRepository extends JpaRepository<AvitoSearchFilter, Long> {
    List<AvitoSearchFilter> findAllByOrderByIdAsc();
}
