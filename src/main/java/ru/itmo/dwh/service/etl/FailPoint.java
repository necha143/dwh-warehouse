package ru.itmo.dwh.service.etl;

/** После какой стадии имитировать сбой. */
public enum FailPoint {
    NONE, EXTRACT, DIMS, FACTS
}
