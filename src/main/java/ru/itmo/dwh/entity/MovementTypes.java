package ru.itmo.dwh.entity;

import java.util.UUID;

/** Фиксированные идентификаторы справочника wh.movement_type (совпадают со скриптом sql/oltp/01_schema.sql). */
public final class MovementTypes {

    public static final UUID RECEIPT = UUID.fromString("00000000-0000-4000-8000-000000000001");
    public static final UUID SHIPMENT = UUID.fromString("00000000-0000-4000-8000-000000000002");
    public static final UUID TRANSFER_OUT = UUID.fromString("00000000-0000-4000-8000-000000000003");
    public static final UUID TRANSFER_IN = UUID.fromString("00000000-0000-4000-8000-000000000004");

    private MovementTypes() {
    }
}
