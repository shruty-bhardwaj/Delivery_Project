package com.tomatolive.dispatch;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface DispatchOfferRepository extends JpaRepository<DispatchOffer, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM DispatchOffer o WHERE o.id = :id")
    Optional<DispatchOffer> findByIdForUpdate(@Param("id") String id);

    List<DispatchOffer> findByRiderIdAndStatusAndExpiresAtAfter(String riderId, String status, Instant now);

    List<DispatchOffer> findByOrderId(String orderId);

    List<DispatchOffer> findByStatusAndExpiresAtBefore(String status, Instant now);

    @Modifying
    @Query("UPDATE DispatchOffer o SET o.status = 'EXPIRED' WHERE o.orderId = :orderId AND o.id <> :acceptedOfferId AND o.status = 'PENDING'")
    void expireOtherPendingOffers(@Param("orderId") String orderId, @Param("acceptedOfferId") String acceptedOfferId);
}
