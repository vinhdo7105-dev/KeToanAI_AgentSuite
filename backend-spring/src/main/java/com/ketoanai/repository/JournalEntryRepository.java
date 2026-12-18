package com.ketoanai.repository;

import com.ketoanai.entity.JournalEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface JournalEntryRepository extends JpaRepository<JournalEntry, Long> {
    boolean existsByEntryNo(String entryNo);
    long countByEntryNoStartingWith(String prefix);
    List<JournalEntry> findByPeriodAndStatus(String period, String status);
    List<JournalEntry> findAllByOrderByEntryDateDescIdDesc();
    List<JournalEntry> findByStatusOrderByEntryDateDescIdDesc(String status);
}
