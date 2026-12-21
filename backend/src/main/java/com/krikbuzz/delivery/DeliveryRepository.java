package com.krikbuzz.delivery;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface DeliveryRepository extends JpaRepository<Delivery, Long> {

    List<Delivery> findByInningsIdOrderByIdAsc(Long inningsId);

    long countByInningsMatchId(Long matchId);
}
