package ru.itmo.dwh.exception;

/** Намеренный (имитированный) сбой ETL для сценария «частичный сбой и повтор». */
public class EtlFailure extends RuntimeException {
    public EtlFailure(String message) {
        super(message);
    }
}
