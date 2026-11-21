package my.help.finance.avito.repository;

import my.help.finance.avito.entity.Apartment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface ApartmentRepository extends JpaRepository<Apartment, Long> {

    Optional<Apartment> findByAvitoId(String avitoId);

    @Modifying
    @Query("delete from Apartment a where a.avitoId not in :ids")
    void deleteOutsideFavorites(@Param("ids") Set<String> ids);

    @Override
    List<Apartment> findAll();

}
