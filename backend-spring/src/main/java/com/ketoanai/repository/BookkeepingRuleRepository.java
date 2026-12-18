package com.ketoanai.repository;

import com.ketoanai.entity.BookkeepingRule;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface BookkeepingRuleRepository extends JpaRepository<BookkeepingRule, Long> {
    List<BookkeepingRule> findAllByOrderByHitCountDesc();
    List<BookkeepingRule> findByActiveTrueOrderByHitCountDesc();
}
