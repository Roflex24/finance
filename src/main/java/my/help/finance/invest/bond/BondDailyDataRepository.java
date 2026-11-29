package my.help.finance.invest.bond;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface BondDailyDataRepository extends JpaRepository<BondDailyData, Long>, JpaSpecificationExecutor<BondDailyData> {
    @Query("""
            select bond from BondDailyData bond
            where bond.date = (select max(snapshot.date) from BondDailyData snapshot)
            order by bond.id desc
            """)
    List<BondDailyData> findLatestSnapshot();
}
