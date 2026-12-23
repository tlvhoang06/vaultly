package com.hoang.vaultly.modules.fund;

import com.hoang.vaultly.common.exception.ErrorCode;
import com.hoang.vaultly.modules.auth.service.JwtService;
import com.hoang.vaultly.modules.fund.dto.request.AssignRoleRequest;
import com.hoang.vaultly.modules.fund.dto.request.FundCreationRequest;
import com.hoang.vaultly.modules.fund.dto.request.FundUpdateRequest;
import com.hoang.vaultly.modules.fund.dto.request.InviteMemberRequest;
import com.hoang.vaultly.modules.fund.dto.request.RemoveRoleRequest;
import com.hoang.vaultly.modules.fund.dto.response.FundCreationResponse;
import com.hoang.vaultly.modules.fund.dto.response.FundMemberResponse;
import com.hoang.vaultly.modules.fund.enums.FundRole;
import com.hoang.vaultly.modules.fund.repository.FundMemberRepository;
import com.hoang.vaultly.modules.fund.service.FundMemberShipService;
import com.hoang.vaultly.modules.fund.service.FundService;
import com.hoang.vaultly.modules.ledger.dto.request.LedgerTransactionRequest;
import com.hoang.vaultly.modules.ledger.dto.response.LedgerTransactionResponse;
import com.hoang.vaultly.modules.ledger.service.LedgerService;
import com.hoang.vaultly.modules.user.entity.User;
import com.hoang.vaultly.modules.user.enums.SystemRole;
import com.hoang.vaultly.modules.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class FundRbacIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FundMemberRepository fundMemberRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private FundService fundService;

    @Autowired
    private FundMemberShipService fundMemberShipService;

    @Autowired
    private LedgerService ledgerService;

    // Users
    private User owner;
    private User manager;
    private User investor;
    private User auditor;
    private User multiRoleUser;
    private User outsider;
    private User invitee;

    // Real JWT access tokens
    private String ownerToken;
    private String managerToken;
    private String investorToken;
    private String auditorToken;
    private String multiRoleToken;
    private String outsiderToken;

    // Fund A (primary test fund)
    private UUID fundAId;
    private UUID managerMemberId;
    private UUID investorMemberId;
    private UUID auditorMemberId;
    private UUID multiRoleMemberId;

    // Fund A seed transactions
    private UUID managerDepositTxId;
    private UUID managerExpenseTxId;
    private UUID investorDepositTxId;

    // Fund B (for Cross-Fund IDOR tests)
    private UUID fundBId;
    private UUID outsiderMemberIdInFundB;
    private UUID fundBDepositTxId;

    @BeforeEach
    void setUp() {
        owner = createUser("owner");
        manager = createUser("manager");
        investor = createUser("investor");
        auditor = createUser("auditor");
        multiRoleUser = createUser("multi");
        outsider = createUser("outsider");
        invitee = createUser("invitee");

        ownerToken = jwtService.generateAccessToken(owner);
        managerToken = jwtService.generateAccessToken(manager);
        investorToken = jwtService.generateAccessToken(investor);
        auditorToken = jwtService.generateAccessToken(auditor);
        multiRoleToken = jwtService.generateAccessToken(multiRoleUser);
        outsiderToken = jwtService.generateAccessToken(outsider);

        // --- Setup Fund A ---
        authenticateAs(owner.getUsername());
        FundCreationResponse fundA = fundService.createFund(
                new FundCreationRequest("Fund Alpha", "Primary RBAC test fund", "VND")
        );
        fundAId = fundA.id();

        FundMemberResponse managerMember = fundMemberShipService.inviteMember(
                fundAId, new InviteMemberRequest(manager.getId(), Set.of(FundRole.FUND_MANAGER))
        );
        managerMemberId = managerMember.fundMemberId();

        FundMemberResponse investorMember = fundMemberShipService.inviteMember(
                fundAId, new InviteMemberRequest(investor.getId(), Set.of(FundRole.FUND_INVESTOR))
        );
        investorMemberId = investorMember.fundMemberId();

        FundMemberResponse auditorMember = fundMemberShipService.inviteMember(
                fundAId, new InviteMemberRequest(auditor.getId(), Set.of(FundRole.FUND_AUDITOR))
        );
        auditorMemberId = auditorMember.fundMemberId();

        FundMemberResponse multiMember = fundMemberShipService.inviteMember(
                fundAId, new InviteMemberRequest(multiRoleUser.getId(), Set.of(FundRole.FUND_INVESTOR, FundRole.FUND_AUDITOR))
        );
        multiRoleMemberId = multiMember.fundMemberId();

        // Seed 3 transactions in Fund A:
        // 1. Manager DEPOSIT 500,000
        // 2. Manager EXPENSE 100,000
        // 3. Investor DEPOSIT 300,000
        authenticateAs(manager.getUsername());
        LedgerTransactionResponse managerDeposit = ledgerService.deposit(
                fundAId, txRequest("500000", "Manager deposit")
        );
        managerDepositTxId = managerDeposit.transactionId();

        LedgerTransactionResponse managerExpense = ledgerService.expense(
                fundAId, txRequest("100000", "Shared fund expense")
        );
        managerExpenseTxId = managerExpense.transactionId();

        authenticateAs(investor.getUsername());
        LedgerTransactionResponse investorDeposit = ledgerService.deposit(
                fundAId, txRequest("300000", "Investor deposit")
        );
        investorDepositTxId = investorDeposit.transactionId();

        // --- Setup Fund B (owned by outsider) ---
        authenticateAs(outsider.getUsername());
        FundCreationResponse fundB = fundService.createFund(
                new FundCreationRequest("Fund Beta", "Cross-fund IDOR test fund", "VND")
        );
        fundBId = fundB.id();

        outsiderMemberIdInFundB = fundMemberRepository
                .findByFund_IdAndUser_Id(fundBId, outsider.getId())
                .orElseThrow()
                .getId();

        LedgerTransactionResponse fundBDeposit = ledgerService.deposit(
                fundBId, txRequest("400000", "Outsider deposit in Fund B")
        );
        fundBDepositTxId = fundBDeposit.transactionId();

        // Sync changes to DB, clear L1 cache, and clear setup SecurityContext
        entityManager.flush();
        entityManager.clear();
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    // ==================== Helper Methods ====================

    private User createUser(String prefix) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return userRepository.save(User.builder()
                .username(prefix + "_" + suffix)
                .password("encoded_pwd")
                .displayName("User " + prefix)
                .systemRole(SystemRole.USER)
                .build());
    }

    private void authenticateAs(String username) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(username, null, List.of())
        );
    }

    private LedgerTransactionRequest txRequest(String amount, String description) {
        return new LedgerTransactionRequest(new BigDecimal(amount), description, UUID.randomUUID());
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    // ==================== 1. Authentication & Outsider ====================

    @Nested
    @DisplayName("Authentication & Outsider Access")
    class AuthenticationAndOutsiderTests {

        @Test
        @DisplayName("Unauthenticated request to protected fund endpoint returns 401")
        void unauthenticatedRequestIsRejected() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}", fundAId))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHENTICATED.getCode()));
        }

        @Test
        @DisplayName("Unauthenticated request to /api/v1/auth/change-password returns 401")
        void unauthenticatedChangePasswordIsRejected() throws Exception {
            mockMvc.perform(post("/api/v1/auth/change-password")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"oldPassword\":\"old123\",\"newPassword\":\"new123\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHENTICATED.getCode()));
        }

        @Test
        @DisplayName("Invalid bearer token and invalid refresh token return 401")
        void invalidTokensReturnUnauthorized() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer("not-a-valid-jwt")))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHENTICATED.getCode()));

            mockMvc.perform(post("/api/v1/auth/refresh")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"not-a-valid-jwt\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(ErrorCode.INVALID_TOKEN.getCode()));
        }

        @Test
        @DisplayName("Authenticated user can create fund and list own funds without fundId permission")
        void authenticatedUserCanCreateAndListMyFunds() throws Exception {
            FundCreationRequest request = new FundCreationRequest("New Personal Fund", "Desc", "USD");

            mockMvc.perform(post("/api/v1/funds")
                            .header(HttpHeaders.AUTHORIZATION, bearer(invitee != null ? jwtService.generateAccessToken(invitee) : outsiderToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(request)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));

            mockMvc.perform(get("/api/v1/funds")
                            .header(HttpHeaders.AUTHORIZATION, bearer(outsiderToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));
        }

        @Test
        @DisplayName("Outsider cannot read fund, members, balance, or transactions of Fund A")
        void outsiderCannotAccessFundA() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(outsiderToken)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(get("/api/v1/funds/{fundId}/members", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(outsiderToken)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/balance", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(outsiderToken)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/transactions", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(outsiderToken)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));
        }

        @Test
        @DisplayName("Non-existent fund ID returns 403 to prevent resource enumeration")
        void nonExistentFundReturnsForbidden() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}", UUID.randomUUID())
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));
        }
    }

    // ==================== 2. FUND_OWNER ====================

    @Nested
    @DisplayName("FUND_OWNER Permissions")
    class OwnerTests {

        @Test
        @DisplayName("Owner can read fund, members, any member balance, and all transactions")
        void ownerCanReadAllFundAndLedgerData() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));

            mockMvc.perform(get("/api/v1/funds/{fundId}/members", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/members/{memberId}/balance", fundAId, investorMemberId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/transactions", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.content", hasSize(3)));
        }

        @Test
        @DisplayName("Owner can update and close fund")
        void ownerCanUpdateAndCloseFund() throws Exception {
            FundUpdateRequest updateRequest = new FundUpdateRequest("Fund Alpha Renamed", "Updated description");

            mockMvc.perform(put("/api/v1/funds/{fundId}", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(updateRequest)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.name").value("Fund Alpha Renamed"));

            mockMvc.perform(patch("/api/v1/funds/{fundId}/close", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("CLOSED"));
        }

        @Test
        @DisplayName("Owner can invite member, assign/remove role, and remove inactive member")
        void ownerCanManageMembersAndRoles() throws Exception {
            InviteMemberRequest inviteRequest = new InviteMemberRequest(invitee.getId(), Set.of(FundRole.FUND_INVESTOR));
            mockMvc.perform(post("/api/v1/funds/{fundId}/members", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(inviteRequest)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));

            AssignRoleRequest assignRequest = new AssignRoleRequest(FundRole.FUND_INVESTOR);
            mockMvc.perform(post("/api/v1/funds/{fundId}/members/{memberId}/roles", fundAId, auditorMemberId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(assignRequest)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));

            RemoveRoleRequest removeRoleRequest = new RemoveRoleRequest(FundRole.FUND_INVESTOR);
            mockMvc.perform(delete("/api/v1/funds/{fundId}/members/{memberId}/roles", fundAId, auditorMemberId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(removeRoleRequest)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));

            // Auditor has 0 balance and no ledger entries -> removable
            mockMvc.perform(delete("/api/v1/funds/{fundId}/members/{memberId}", fundAId, auditorMemberId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));
        }

        @Test
        @DisplayName("Owner can deposit, withdraw, and record expense")
        void ownerCanPerformAllLedgerTransactions() throws Exception {
            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/deposit", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("200000", "Owner deposit"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));

            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/withdrawal", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("50000", "Owner withdrawal"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));

            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/expense", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("50000", "Owner expense"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));
        }
    }

    // ==================== 3. FUND_MANAGER ====================

    @Nested
    @DisplayName("FUND_MANAGER Permissions")
    class ManagerTests {

        @Test
        @DisplayName("Manager can read all ledger data, any member balance, and execute deposit/withdraw/expense")
        void managerCanOperateLedgerAndReadAll() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken)))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/v1/funds/{fundId}/members", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken)))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/members/{memberId}/balance", fundAId, investorMemberId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken)))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/transactions", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.content", hasSize(3)));

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/transactions/{txId}", fundAId, investorDepositTxId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken)))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/deposit", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("100000", "Manager deposit"))))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/withdrawal", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("100000", "Manager withdrawal"))))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/expense", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("50000", "Manager expense"))))
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("Manager cannot update/close fund or manage members/roles")
        void managerCannotManageFundOrMembers() throws Exception {
            mockMvc.perform(put("/api/v1/funds/{fundId}", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new FundUpdateRequest("Hacked", "Desc"))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(patch("/api/v1/funds/{fundId}/close", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(post("/api/v1/funds/{fundId}/members", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new InviteMemberRequest(invitee.getId(), Set.of(FundRole.FUND_INVESTOR)))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(post("/api/v1/funds/{fundId}/members/{memberId}/roles", fundAId, auditorMemberId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AssignRoleRequest(FundRole.FUND_INVESTOR))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(delete("/api/v1/funds/{fundId}/members/{memberId}/roles", fundAId, multiRoleMemberId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RemoveRoleRequest(FundRole.FUND_AUDITOR))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(delete("/api/v1/funds/{fundId}/members/{memberId}", fundAId, auditorMemberId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(managerToken)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));
        }
    }

    // ==================== 4. FUND_INVESTOR ====================

    @Nested
    @DisplayName("FUND_INVESTOR Permissions & Data Scope")
    class InvestorTests {

        @Test
        @DisplayName("Investor can read fund, members, fund balance, and deposit/withdraw own equity")
        void investorCanReadAndDepositWithdraw() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken)))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/v1/funds/{fundId}/members", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken)))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/balance", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken)))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/deposit", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("100000", "Investor deposit"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));

            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/withdrawal", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("50000", "Investor withdrawal"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));
        }

        @Test
        @DisplayName("Investor cannot record expense, update/close fund, or invite members")
        void investorCannotExpenseOrManageFund() throws Exception {
            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/expense", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("50000", "Unauthorized expense"))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(put("/api/v1/funds/{fundId}", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new FundUpdateRequest("Hacked", "Desc"))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(patch("/api/v1/funds/{fundId}/close", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(post("/api/v1/funds/{fundId}/members", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new InviteMemberRequest(invitee.getId(), Set.of(FundRole.FUND_INVESTOR)))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));
        }

        @Test
        @DisplayName("Investor can view own member balance, but is blocked from viewing another member's balance")
        void investorCanViewOnlyOwnBalance() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/members/{memberId}/balance", fundAId, investorMemberId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000))
                    .andExpect(jsonPath("$.data.memberId").value(investorMemberId.toString()));

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/members/{memberId}/balance", fundAId, managerMemberId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));
        }

        @Test
        @DisplayName("Investor sees only own transactions and public EXPENSE transactions in list")
        void investorSeesOnlyOwnTransactionsAndPublicExpenses() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/transactions", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.content", hasSize(2)))
                    .andExpect(jsonPath("$.data.content[*].transactionId",
                            containsInAnyOrder(
                                    managerExpenseTxId.toString(),
                                    investorDepositTxId.toString()
                            )));
        }

        @Test
        @DisplayName("Investor can view own and public EXPENSE transaction details, but is blocked on other member's deposit")
        void investorTransactionDetailScope() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/transactions/{txId}", fundAId, investorDepositTxId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/transactions/{txId}", fundAId, managerExpenseTxId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(1000));

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/transactions/{txId}", fundAId, managerDepositTxId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(investorToken)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));
        }
    }

    // ==================== 5. FUND_AUDITOR ====================

    @Nested
    @DisplayName("FUND_AUDITOR Permissions (Read-Only)")
    class AuditorTests {

        @Test
        @DisplayName("Auditor can read fund, members, all balances, and all transactions")
        void auditorCanReadAllData() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(auditorToken)))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/v1/funds/{fundId}/members", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(auditorToken)))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/balance", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(auditorToken)))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/members/{memberId}/balance", fundAId, investorMemberId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(auditorToken)))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/transactions", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(auditorToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.content", hasSize(3)));

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/transactions/{txId}", fundAId, managerDepositTxId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(auditorToken)))
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("Auditor cannot deposit, withdraw, record expense, update, or close fund")
        void auditorCannotMutateAnything() throws Exception {
            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/deposit", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(auditorToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("100000", "Auditor deposit"))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/withdrawal", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(auditorToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("100000", "Auditor withdrawal"))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/expense", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(auditorToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("50000", "Auditor expense"))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(put("/api/v1/funds/{fundId}", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(auditorToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new FundUpdateRequest("Hacked", "Desc"))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(patch("/api/v1/funds/{fundId}/close", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(auditorToken)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));
        }
    }

    // ==================== 6. Multi-Role Union ====================

    @Nested
    @DisplayName("Multi-Role Permissions (INVESTOR + AUDITOR)")
    class MultiRoleTests {

        @Test
        @DisplayName("User with INVESTOR + AUDITOR gets union of permissions, without EXPENSE or FUND_UPDATE")
        void multiRoleGetsUnionOfPermissions() throws Exception {
            // From AUDITOR: READ_ALL on balances and transactions
            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/members/{memberId}/balance", fundAId, managerMemberId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(multiRoleToken)))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/transactions", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(multiRoleToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.content", hasSize(3)));

            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/transactions/{txId}", fundAId, managerDepositTxId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(multiRoleToken)))
                    .andExpect(status().isOk());

            // From INVESTOR: DEPOSIT and WITHDRAWAL
            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/deposit", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(multiRoleToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("150000", "Multi-role deposit"))))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/withdrawal", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(multiRoleToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("50000", "Multi-role withdrawal"))))
                    .andExpect(status().isOk());

            // Neither role grants EXPENSE or FUND_UPDATE
            mockMvc.perform(post("/api/v1/funds/{fundId}/ledger/expense", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(multiRoleToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(txRequest("50000", "Forbidden expense"))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));

            mockMvc.perform(put("/api/v1/funds/{fundId}", fundAId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(multiRoleToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new FundUpdateRequest("Hacked", "Desc"))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));
        }
    }

    // ==================== 7. Cross-Fund IDOR ====================

    @Nested
    @DisplayName("Cross-Fund IDOR Prevention")
    class CrossFundIdorTests {

        @Test
        @DisplayName("Owner of Fund A cannot read Member B's balance via Fund A URL")
        void ownerOfFundACannotReadMemberFromFundB() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/members/{memberId}/balance", fundAId, outsiderMemberIdInFundB)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value(ErrorCode.FUND_MEMBER_NOT_FOUND.getCode()));
        }

        @Test
        @DisplayName("Owner of Fund A cannot read Transaction B's detail via Fund A URL")
        void ownerOfFundACannotReadTransactionFromFundB() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}/ledger/transactions/{txId}", fundAId, fundBDepositTxId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value(ErrorCode.TRANSACTION_NOT_FOUND.getCode()));
        }

        @Test
        @DisplayName("Owner of Fund A cannot access Fund B directly")
        void ownerOfFundACannotAccessFundBDirectly() throws Exception {
            mockMvc.perform(get("/api/v1/funds/{fundId}", fundBId)
                            .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED_ACTION.getCode()));
        }
    }
}
