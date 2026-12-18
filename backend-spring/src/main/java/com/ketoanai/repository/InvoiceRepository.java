package com.ketoanai.repository;

import com.ketoanai.entity.Invoice;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {
    List<Invoice> findAllByOrderByInvoiceDateDescIdDesc();
    List<Invoice> findByPaymentStatusNotOrderByDueDateAsc(String paymentStatus);
    List<Invoice> findByInvoiceNoAndPartnerName(String invoiceNo, String partnerName);
}
