package com.ketoanai.repository;

import com.ketoanai.entity.AiProposal;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface AiProposalRepository extends JpaRepository<AiProposal, Long> {
    List<AiProposal> findByStatusOrderByIdDesc(String status);
    List<AiProposal> findAllByOrderByIdDesc();
    long countByStatus(String status);
}
