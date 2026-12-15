package com.hoang.vaultly.modules.ledger.service;

import com.hoang.vaultly.common.exception.AppException;
import com.hoang.vaultly.common.exception.ErrorCode;
import com.hoang.vaultly.modules.fund.entity.Fund;
import com.hoang.vaultly.modules.fund.entity.FundMember;
import com.hoang.vaultly.modules.fund.enums.FundPermission;
import com.hoang.vaultly.modules.fund.enums.FundStatus;
import com.hoang.vaultly.modules.fund.repository.FundMemberRepository;
import com.hoang.vaultly.modules.fund.repository.FundRepository;
import com.hoang.vaultly.modules.fund.security.FundSecurityService;
import com.hoang.vaultly.modules.ledger.dto.request.LedgerTransactionRequest;
import com.hoang.vaultly.modules.ledger.dto.response.FundBalanceResponse;
import com.hoang.vaultly.modules.ledger.dto.response.LedgerTransactionDetailResponse;
import com.hoang.vaultly.modules.ledger.dto.response.LedgerTransactionResponse;
import com.hoang.vaultly.modules.ledger.dto.response.MemberBalanceResponse;
import com.hoang.vaultly.modules.ledger.entity.LedgerAccount;
import com.hoang.vaultly.modules.ledger.entity.LedgerTransaction;
import com.hoang.vaultly.modules.ledger.enums.AccountType;
import com.hoang.vaultly.modules.ledger.enums.EntryType;
import com.hoang.vaultly.modules.ledger.enums.TransactionStatus;
import com.hoang.vaultly.modules.ledger.enums.TransactionType;
import com.hoang.vaultly.modules.ledger.mapper.TransactionResponseMapper;
import com.hoang.vaultly.modules.ledger.repository.LedgerAccountRepository;
import com.hoang.vaultly.modules.ledger.repository.LedgerTransactionRepository;
import com.hoang.vaultly.modules.user.entity.User;
import com.hoang.vaultly.modules.user.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LedgerService {
    private final FundRepository fundRepository;
    private final FundMemberRepository fundMemberRepository;
    private final LedgerAccountRepository ledgerAccountRepository;
    private final LedgerTransactionRepository ledgerTransactionRepository;

    private final UserService userService;
    private final FundSecurityService fundSecurityService;

    private final TransactionResponseMapper transactionResponseMapper;

    /**
     * DEPOSIT: member sends money to fund
     * - DEBIT: CASH
     * - CREDIT: MEMBER_EQUITY
     */
    @Transactional
    public LedgerTransactionResponse deposit(UUID fundId, LedgerTransactionRequest request) {
        Fund fund = getFund(fundId);
        if (fund.getStatus() == FundStatus.CLOSED) {
            throw new AppException(ErrorCode.FUND_IS_CLOSED);
        }
        User currentUser = userService.getCurrentUser();
        FundMember fundMember = getMember(fundId, currentUser.getId());

        // Check unique idempotency key
        checkIdempotencyKey(fundId, request.idempotencyKey());

        // Find member and fund ledger account
        LedgerAccount cashAccount = getFundAccount(fund.getId(), AccountType.CASH);
        LedgerAccount memberEquityAccount = getMemberAccount(fundMember.getId(), AccountType.MEMBER_EQUITY);

        // Create transaction
        LedgerTransaction ledgerTransaction = LedgerTransaction.builder()
                .transactionType(TransactionType.DEPOSIT)
                .transactionStatus(TransactionStatus.COMPLETED)
                .amount(request.amount())
                .createdBy(currentUser)
                .fund(fund)
                .description(request.description())
                .idempotencyKey(request.idempotencyKey())
                .build();

        ledgerTransaction.recordEntry(cashAccount, EntryType.DEBIT, request.amount());
        ledgerTransaction.recordEntry(memberEquityAccount, EntryType.CREDIT, request.amount());

        LedgerTransaction savedTransaction = ledgerTransactionRepository.save(ledgerTransaction);

        return transactionResponseMapper.toLedgerTransactionResponse(savedTransaction);
    }

    /**
     * WITHDRAWAL: member withdraws money from fund
     * - DEBIT: MEMBER_EQUITY
     * - CREDIT: CASH
     */
    @Transactional
    public LedgerTransactionResponse withdrawal(UUID fundId, LedgerTransactionRequest request) {
        Fund fund = getFund(fundId);
        if (fund.getStatus() == FundStatus.CLOSED) {
            throw new AppException(ErrorCode.FUND_IS_CLOSED);
        }
        User currentUser = userService.getCurrentUser();
        FundMember fundMember = getMember(fundId, currentUser.getId());

        // Check unique idempotency key
        checkIdempotencyKey(fundId, request.idempotencyKey());

        // Find member and fund ledger accounts
        LedgerAccount cashAccount = getFundAccountForUpdate(fundId, AccountType.CASH);
        LedgerAccount memberAccount = getMemberAccountForUpdate(fundMember.getId(), AccountType.MEMBER_EQUITY);

        // Check if member equity is withdrawable
        BigDecimal memberEquity = getBalance(memberAccount);
        if (memberEquity.compareTo(request.amount()) < 0) {
            throw new AppException(ErrorCode.INSUFFICIENT_MEMBER_EQUITY);
        }

        // Check if remaining fund actual cash is enough for withdrawal
        BigDecimal fundCash = getBalance(cashAccount);
        if (fundCash.compareTo(request.amount()) < 0) {
            throw new AppException(ErrorCode.INSUFFICIENT_FUND_CASH);
        }

        // Create transaction
        LedgerTransaction ledgerTransaction = LedgerTransaction.builder()
                .transactionType(TransactionType.WITHDRAWAL)
                .transactionStatus(TransactionStatus.COMPLETED)
                .amount(request.amount())
                .fund(fund)
                .createdBy(currentUser)
                .description(request.description())
                .idempotencyKey(request.idempotencyKey())
                .build();

        ledgerTransaction.recordEntry(cashAccount, EntryType.CREDIT, request.amount());
        ledgerTransaction.recordEntry(memberAccount, EntryType.DEBIT, request.amount());

        LedgerTransaction savedTransaction = ledgerTransactionRepository.save(ledgerTransaction);

        return transactionResponseMapper.toLedgerTransactionResponse(savedTransaction);
    }

    /**
     * expense() tracks the money spent by storing in an expense ledger account
     * EXPENSE: fund export money on investments, expenses, etc.
     * - DEBIT: EXPENSE
     * - CREDIT: CASH
     */
    @Transactional
    public LedgerTransactionResponse expense(UUID fundId, LedgerTransactionRequest request) {
        Fund fund = getFund(fundId);
        if (fund.getStatus() == FundStatus.CLOSED) {
            throw new AppException(ErrorCode.FUND_IS_CLOSED);
        }
        User currentUser = userService.getCurrentUser();
        FundMember fundMember = getMember(fundId, currentUser.getId());

        // Check unique idempotency key
        checkIdempotencyKey(fundId, request.idempotencyKey());

        // Find expense and cash ledger accounts
        LedgerAccount cashAccount = getFundAccountForUpdate(fundId, AccountType.CASH);
        LedgerAccount expenseAccount = getFundAccountForUpdate(fundId, AccountType.EXPENSE);

        // Check if fund cash is sufficient
        BigDecimal fundCash = getBalance(cashAccount);
        if (fundCash.compareTo(request.amount()) < 0) {
            throw new AppException(ErrorCode.INSUFFICIENT_FUND_CASH);
        }


        // Create transaction
        LedgerTransaction ledgerTransaction = LedgerTransaction.builder()
                .transactionType(TransactionType.EXPENSE)
                .transactionStatus(TransactionStatus.COMPLETED)
                .amount(request.amount())
                .fund(fund)
                .createdBy(currentUser)
                .description(request.description())
                .idempotencyKey(request.idempotencyKey())
                .build();

        ledgerTransaction.recordEntry(cashAccount, EntryType.CREDIT, request.amount());
        ledgerTransaction.recordEntry(expenseAccount, EntryType.DEBIT, request.amount());

        LedgerTransaction savedTransaction = ledgerTransactionRepository.save(ledgerTransaction);

        return transactionResponseMapper.toLedgerTransactionResponse(savedTransaction);
    }

    /**
     * Get balance of fund expense, fund cash and current user's equity
     *
     * @return FundBalanceResponse
     */
    @Transactional(readOnly = true)
    public FundBalanceResponse getFundBalance(UUID fundId) {
        Fund fund = getFund(fundId);
        User currentUser = userService.getCurrentUser();
        FundMember fundMember = getMember(fundId, currentUser.getId());

        LedgerAccount cashAccount = getFundAccount(fundId, AccountType.CASH);
        LedgerAccount expenseAccount = getFundAccount(fundId, AccountType.EXPENSE);
        LedgerAccount memberEquity = getMemberAccount(fundMember.getId(), AccountType.MEMBER_EQUITY);

        return new FundBalanceResponse(fundId, fund.getCurrency(), getBalance(cashAccount), getBalance(expenseAccount),
                getBalance(memberEquity));
    }

    @Transactional(readOnly = true)
    public MemberBalanceResponse getMemberBalance(UUID fundId, UUID memberId) {
        Fund fund = getFund(fundId);
        User currentUser = userService.getCurrentUser();
        getMember(fundId, currentUser.getId());

        FundMember targetMember = fundMemberRepository
                .findByIdAndFund_Id(memberId, fundId)
                .orElseThrow(() -> new AppException(ErrorCode.FUND_MEMBER_NOT_FOUND));

        LedgerAccount memberEquity = getMemberAccount(targetMember.getId(), AccountType.MEMBER_EQUITY);

        return new MemberBalanceResponse(
                fundId,
                targetMember.getId(),
                targetMember.getUser().getId(),
                fund.getCurrency(),
                getBalance(memberEquity)
        );
    }

    /**
     * Get the transaction log
     *
     * @return a page of LedgerTransactionResponse
     */
    @Transactional(readOnly = true)
    public Page<LedgerTransactionResponse> getTransactions(UUID fundId, Pageable pageable) {
        // Ensure fund exists and member the service caller belongs to fund
        getFund(fundId);
        User currentUser = userService.getCurrentUser();
        getMember(fundId, currentUser.getId());

        // Add row-level access control at the database layer:
        // LEDGER_READ_ALL (OWNER, MANAGER, AUDITOR): view all transactions in the fund.
        // LEDGER_READ_OWN only (INVESTOR): view only public EXPENSE transactions and their own DEPOSIT/WITHDRAWAL records.
        boolean canReadAll = fundSecurityService.hasPermission(fundId, FundPermission.LEDGER_READ_ALL);
        Page<LedgerTransaction> transactions = canReadAll ? ledgerTransactionRepository.findByFund_Id(fundId,
                pageable) : ledgerTransactionRepository.findTransactionsForMember(fundId,
               currentUser.getId(), pageable);

        return transactions.map(transactionResponseMapper::toLedgerTransactionResponse);
    }

    @Transactional(readOnly = true)
    public LedgerTransactionDetailResponse getTransactionDetail(UUID fundId, UUID transactionId) {
        getFund(fundId);
        User currentUser = userService.getCurrentUser();
        getMember(fundId, currentUser.getId());

        LedgerTransaction transaction =
                ledgerTransactionRepository
                        .findByIdAndFund_Id(transactionId, fundId)
                        .orElseThrow(() -> new AppException(ErrorCode.TRANSACTION_NOT_FOUND));

        // Users without LEDGER_READ_ALL may only view public fund expenses or transactions they created.
        boolean canReadAll = fundSecurityService.hasPermission(fundId, FundPermission.LEDGER_READ_ALL);
        boolean isPublicExpense = transaction.getTransactionType() == TransactionType.EXPENSE;
        boolean isTransactionOwner = transaction.getCreatedBy().getId().equals(currentUser.getId());

        if(!canReadAll && !isPublicExpense && !isTransactionOwner){
            throw new AppException(ErrorCode.UNAUTHORIZED_ACTION);
        }

        return transactionResponseMapper.toLedgerTransactionDetailResponse(transaction);
    }

    private Fund getFund(UUID fundId) {
        return fundRepository.findById(fundId).orElseThrow(() -> new AppException(ErrorCode.FUND_NOT_FOUND));
    }

    private FundMember getMember(UUID fundId, UUID userId) {
        return fundMemberRepository
                .findByFund_IdAndUser_Id(fundId, userId)
                .orElseThrow(() -> new AppException(ErrorCode.FUND_MEMBER_NOT_FOUND));
    }

    private LedgerAccount getFundAccount(UUID fundId, AccountType type) {
        return ledgerAccountRepository
                .findByFund_IdAndAccountType(fundId, type)
                .orElseThrow(() -> new AppException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND));
    }

    private LedgerAccount getMemberAccount(UUID memberId, AccountType type) {
        return ledgerAccountRepository
                .findByFundMember_IdAndAccountType(memberId, type)
                .orElseThrow(() -> new AppException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND));
    }

    private LedgerAccount getFundAccountForUpdate(UUID fundId, AccountType type) {
        return ledgerAccountRepository
                .findFundAccountForUpdate(fundId, type)
                .orElseThrow(() -> new AppException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND));
    }

    private LedgerAccount getMemberAccountForUpdate(UUID memberId, AccountType type) {
        return ledgerAccountRepository
                .findMemberAccountForUpdate(memberId, type)
                .orElseThrow(() -> new AppException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND));
    }

    private BigDecimal getBalance(LedgerAccount account) {
        return ledgerAccountRepository.calculateAccountBalance(account.getId(),
                account.getAccountType().getNormalSide());
    }

    private void checkIdempotencyKey(UUID fundId, UUID idempotencyKey) {
        if (ledgerTransactionRepository.existsByFund_IdAndIdempotencyKey(fundId, idempotencyKey)) {
            throw new AppException(ErrorCode.TRANSACTION_DUPLICATE);
        }
    }
}
