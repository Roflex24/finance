package my.help.finance.invest.deposit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DepositRateRepository extends JpaRepository<DepositRateEntity, Long>, JpaSpecificationExecutor<DepositRateEntity> {
    @Query("""
            select deposit from DepositRateEntity deposit
            where deposit.parseDate = (select max(snapshot.parseDate) from DepositRateEntity snapshot)
            order by deposit.id desc
            """)
    List<DepositRateEntity> findLatestSnapshot();
}
