package com.example.Billing.infrastructure.persistence.repository;

import com.example.Billing.infrastructure.persistence.document.InvoiceDocument;
import com.example.Billing.shared.enums.InvoiceStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface InvoiceRepository extends MongoRepository<InvoiceDocument, String> {

    Optional<InvoiceDocument> findByInvoiceId(String invoiceId);

    @Query(value = "{ 'userId': ?0 }", fields = "{ 'pdfContent': 0 }")
    Page<InvoiceDocument> findByUserIdOrderByIssuedDateDesc(String userId, Pageable pageable);

    @Query(value = "{ 'userId': ?0, $or: [ { 'billingPeriod.startDate': { $lte: ?2 }, 'billingPeriod.endDate': { $gte: ?1 } }, { 'billingPeriod': null, 'issuedDate': { $gte: ?1, $lte: ?2 } } ] }", fields = "{ 'pdfContent': 0 }")
    Page<InvoiceDocument> findByUserIdAndPeriodOverlapOrderByIssuedDateDesc(
        String userId,
        Instant startDate,
        Instant endDate,
        Pageable pageable
    );

    @Query(value = "{ 'userId': ?0, 'billingPeriod.startDate': { $gte: ?1, $lte: ?2 } }", fields = "{ 'pdfContent': 0 }")
    List<InvoiceDocument> findByUserIdAndBillingPeriod_StartDateBetween(
        String userId,
        Instant startDate,
        Instant endDate
    );

    Optional<InvoiceDocument> findByUserIdAndBillingPeriod_StartDateAndBillingPeriod_EndDate(
        String userId,
        Instant startDate,
        Instant endDate
    );

    @Query(value = "{ 'status': ?0 }", fields = "{ 'pdfContent': 0 }")
    List<InvoiceDocument> findByStatusOrderByDueDateAsc(InvoiceStatus status);

    long countByUserIdAndStatus(String userId, InvoiceStatus status);

    List<InvoiceDocument> findByPaymentIntentId(String paymentIntentId);

    long deleteAllByUserId(String userId);
}
