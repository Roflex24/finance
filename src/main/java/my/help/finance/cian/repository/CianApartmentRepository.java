package my.help.finance.cian.repository;

import my.help.finance.cian.entity.CianApartment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CianApartmentRepository extends JpaRepository<CianApartment, Long> {

    Optional<CianApartment> findByCianId(String cianId);

    @Override
    List<CianApartment> findAll();

}
