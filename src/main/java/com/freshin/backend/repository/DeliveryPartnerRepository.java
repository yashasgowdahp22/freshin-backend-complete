package com.freshin.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.freshin.backend.entity.DeliveryPartner;

public interface DeliveryPartnerRepository extends JpaRepository<DeliveryPartner, Long> {

    boolean existsByPhone(String phone);

    boolean existsByPhoneAndIdNot(String phone, Long id);

    List<DeliveryPartner> findAllByOrderByNameAsc();

    List<DeliveryPartner> findByStatusOrderByNameAsc(String status);
}
