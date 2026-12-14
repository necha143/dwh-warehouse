package ru.itmo.dwh.exception;

/** Непроверяемая обёртка над SQLException, чтобы не засорять код try/catch. */
public class DbException extends RuntimeException {
    public DbException(String message, Throwable cause) {
        super(message, cause);
    }
}
