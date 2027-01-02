package com.hoang.vaultly.modules.ledger.entity;

import com.hoang.vaultly.common.exception.AppException;
import com.hoang.vaultly.common.exception.ErrorCode;
import com.hoang.vaultly.modules.fund.entity.Fund;
import com.hoang.vaultly.modules.ledger.enums.EntryType;
import com.hoang.vaultly.modules.ledger.enums.TransactionStatus;
import com.hoang.vaultly.modules.ledger.enums.TransactionType;
import com.hoang.vaultly.modules.user.entity.User;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Builder
@AllArgsConstructor
@Getter
@Entity
@NoArgsConstructor
@Table(name = "ledger_transaction", uniqueConstraints = @UniqueConstraint(columnNames = {"fund_id",
        "idempotency_key"}))
public class LedgerTransaction {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;

    @Builder.Default
    @OneToMany(fetch = FetchType.LAZY, mappedBy = "transaction", cascade = CascadeType.PERSIST)
    List<LedgerEntry> ledgerEntries = new ArrayList<>();

    @Column(nullable = false, updatable = false, precision = 19, scale = 4)
    BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    TransactionStatus transactionStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    TransactionType transactionType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fund_id", nullable = false, updatable = false)
    Fund fund;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by", nullable = false, updatable = false)
    User createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    Instant createdAt;

    String description;

    @Column(name = "idempotency_key", nullable = false, updatable = false)
    UUID idempotencyKey;

    @PrePersist
    @PreUpdate
    public void validateDoubleEntryBalance(){
        // LedgerEntries should contain at least two entries
        if(this.ledgerEntries == null || this.ledgerEntries.size() < 2){
            throw new AppException(ErrorCode.INVALID_TRANSACTION_ENTRIES);
        }

        BigDecimal totalCredit = BigDecimal.ZERO;
        BigDecimal totalDebit = BigDecimal.ZERO;

        for(var entry : ledgerEntries){
            BigDecimal entryAmount = entry.getAmount();
            // Ensure entryAmount is positive
            if(entryAmount == null || entryAmount.compareTo(BigDecimal.ZERO) <= 0){
                throw new AppException(ErrorCode.INVALID_TRANSACTION_AMOUNT);
            }

            if(entry.getEntryType() == EntryType.DEBIT){
                totalDebit = totalDebit.add(entryAmount);
            }
            else if(entry.getEntryType() == EntryType.CREDIT){
                totalCredit = totalCredit.add(entryAmount);
            }
        }
        // Check SUM(DEBIT) == SUM(CREDIT)
        if(totalDebit.compareTo(totalCredit) != 0){
            throw new AppException(ErrorCode.UNBALANCED_TRANSACTION);
        }

        // Check SUM(DEBIT) == declared amount
        if(this.amount == null || totalDebit.compareTo(this.amount) != 0){
            throw new AppException(ErrorCode.TRANSACTION_AMOUNT_MISMATCH);
        }
    }
    public void recordEntry(LedgerAccount account, EntryType entryType, BigDecimal amount) {
        LedgerEntry entry = LedgerEntry.builder()
                .entryType(entryType)
                .ledgerAccount(account)
                .amount(amount)
                .transaction(this)
                .build();
        this.ledgerEntries.add(entry);
    }
}
