package com.tidewise.wallet;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ConsentEventRepository extends JpaRepository<ConsentEvent, Long> {

    /** Her current choice: the latest event. */
    Optional<ConsentEvent> findFirstByPhoneOrderByIdDesc(String phone);

    boolean existsByPhone(String phone);

    List<ConsentEvent> findAllByOrderByIdAsc();

    /** Demo reset only (first-call): the prototype forgets her choices so the offer can be shown again. */
    @Modifying
    @Query("delete from ConsentEvent e where e.phone = :phone")
    void deleteByPhone(@Param("phone") String phone);
}
