package com.freshin.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.freshin.backend.entity.Market;

public interface MarketRepository extends JpaRepository<Market, Long> {

    Optional<Market> findByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, Long id);

    List<Market> findByActiveTrueOrderByIdAsc();

    List<Market> findAllByOrderByIdAsc();
}
