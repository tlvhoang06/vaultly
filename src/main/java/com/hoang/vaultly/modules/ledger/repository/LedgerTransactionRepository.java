package com.hoang.vaultly.modules.ledger.repository;

import com.hoang.vaultly.modules.ledger.entity.LedgerTransaction;
import com.hoang.vaultly.modules.ledger.enums.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LedgerTransactionRepository extends JpaRepository<LedgerTransaction, UUID> {
    boolean existsByFund_IdAndIdempotencyKey(UUID fundId, UUID idempotencyKey);
    List<LedgerTransaction> findByFund_IdOrderByCreatedAtDesc(UUID fundId);
    Page<LedgerTransaction> findByFund_Id(UUID fundId, Pageable pageable);
    Optional<LedgerTransaction> findByIdAndFund_Id(UUID transactionId, UUID fundId);

    @Query("""
        SELECT t
        FROM LedgerTransaction t
        WHERE t.fund.id = :fundId
        AND (t.createdBy.id = :userId OR t.transactionType = :type)
""")
    Page<LedgerTransaction> findTransactionsForMember(
            @Param("fundId") UUID fundId,
            @Param("userId") UUID userId,
            @Param("type") TransactionType type,
            Pageable pageable
    );
    default Page<LedgerTransaction> findTransactionsForMember(
            UUID fundId,
            UUID userId,
            Pageable pageable
    ){
        return findTransactionsForMember(fundId, userId,  TransactionType.EXPENSE, pageable);
    }
}
