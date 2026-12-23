package com.hoang.vaultly.common.exception;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.FieldDefaults;
import org.springframework.http.HttpStatus;

@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Getter
public enum ErrorCode {
    // User Exception
    INVALID_CREDENTIALS(1001, "Invalid username or password", HttpStatus.UNAUTHORIZED),
    USER_NOT_FOUND(1002, "User not found", HttpStatus.NOT_FOUND),
    USERNAME_EXISTS(1003, "Username existed", HttpStatus.BAD_REQUEST),
    NEW_PASSWORD_SAME_AS_OLD(1004, "New password is similar to old password", HttpStatus.BAD_REQUEST),
    UNAUTHORIZED_ACTION(1005, "You do not have permission to perform this action", HttpStatus.FORBIDDEN),
    UNAUTHENTICATED(1006, "Unauthenticated", HttpStatus.UNAUTHORIZED),

    // JWT Exception
    INVALID_TOKEN(1101, "Invalid Token", HttpStatus.UNAUTHORIZED),
    EXPIRED_TOKEN(1102, "Expired Token", HttpStatus.UNAUTHORIZED),

    // Fund Exception
    FUND_NOT_FOUND(1201, "Fund not found", HttpStatus.NOT_FOUND),
    FUND_IS_CLOSED(1202, "Fund is closed and cannot perform this operation", HttpStatus.BAD_REQUEST),

    // Fund Member Exception
    FUND_MEMBER_NOT_FOUND(1301, "Fund member not found", HttpStatus.NOT_FOUND),
    MEMBER_NOT_IN_FUND(1302, "Member does not belong to fund", HttpStatus.BAD_REQUEST),
    MEMBER_ROLE_EXISTS(1303, "Member already had this role", HttpStatus.BAD_REQUEST),
    MEMBER_ROLE_NOT_FOUND(1304, "Member does not have this role", HttpStatus.NOT_FOUND),
    CANNOT_REMOVE_OWNER(1305, "Fund has to have at least 1 owner", HttpStatus.BAD_REQUEST),
    CANNOT_ASSIGN_OWNER(1306, "Fund has to have at most 1 owner", HttpStatus.BAD_REQUEST),
    ALREADY_FUND_MEMBER(1307, "User is already in this fund", HttpStatus.BAD_REQUEST),
    MEMBER_MUST_HAVE_ONE_ROLE(1308, "Member must have at least one role", HttpStatus.BAD_REQUEST),
    CANNOT_REMOVE_MEMBER_WITH_TRANSACTIONS(1309, "Cannot remove member with transaction history",
            HttpStatus.BAD_REQUEST),
    MEMBER_HAS_ACTIVE_BALANCE(1310, "Member still has balance in fund", HttpStatus.BAD_REQUEST),

    // Ledger Exception
    INSUFFICIENT_MEMBER_EQUITY(1401, "Member equity is insufficient", HttpStatus.BAD_REQUEST),
    INSUFFICIENT_FUND_CASH(1402, "Fund cash is insufficient", HttpStatus.BAD_REQUEST),
    LEDGER_ACCOUNT_NOT_FOUND(1403, "Ledger account not found", HttpStatus.BAD_REQUEST),

    // Transaction Exception
    TRANSACTION_DUPLICATE(1501, "Idempotency key hits, this transaction exists", HttpStatus.BAD_REQUEST),
    TRANSACTION_NOT_FOUND(1502, "Transaction not found", HttpStatus.NOT_FOUND),
    UNBALANCED_TRANSACTION(1503, "Transaction debits and credits must be equal", HttpStatus.BAD_REQUEST),
    INVALID_TRANSACTION_ENTRIES(1504, "Transaction must contain at least two ledger entries", HttpStatus.BAD_REQUEST),
    TRANSACTION_AMOUNT_MISMATCH(1505, "Transaction total amount must match total debited amount", HttpStatus.BAD_REQUEST),
    INVALID_TRANSACTION_AMOUNT(1506, "Transaction amount must be positive", HttpStatus.BAD_REQUEST),

    // Common / System Exception
    INVALID_REQUEST(4000, "Invalid request data", HttpStatus.BAD_REQUEST),
    DATA_CONFLICT(4009, "Data conflict or duplicate constraint violation", HttpStatus.CONFLICT),
    INTERNAL_SERVER_ERROR(9999, "Internal server error", HttpStatus.INTERNAL_SERVER_ERROR);

    int code;
    String message;
    HttpStatus statusCode;

    ErrorCode(int code, String message, HttpStatus statusCode) {
        this.code = code;
        this.message = message;
        this.statusCode = statusCode;
    }
}
