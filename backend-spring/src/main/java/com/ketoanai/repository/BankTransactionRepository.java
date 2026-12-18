package com.ketoanai.repository;

import com.ketoanai.entity.BankTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface BankTransactionRepository extends JpaRepository<BankTransaction, Long> {
    Optional<BankTransaction> findByTxRef(String txRef);
    boolean existsByTxRef(String txRef);
    List<BankTransaction> findAllByOrderByTxDateDescIdDesc();
    List<BankTransaction> findByMatchStatusNotOrderByTxDateAscIdAsc(String matchStatus);
    long countByMatchStatusNot(String matchStatus);
}
