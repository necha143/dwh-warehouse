CREATE SCHEMA IF NOT EXISTS wh;


-- При любом UPDATE updated_at выставляется автоматически.
CREATE OR REPLACE FUNCTION wh.set_updated_at() RETURNS trigger AS
$$
BEGIN
    NEW.updated_at := clock_timestamp();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;


-- Справочники
CREATE TABLE IF NOT EXISTS wh.category
(
    id         UUID                     NOT NULL,
    name       VARCHAR(100)             NOT NULL,
    is_deleted BOOLEAN                  NOT NULL DEFAULT false,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_category PRIMARY KEY (id),
    CONSTRAINT uq_category_name UNIQUE (name)
);

CREATE TABLE IF NOT EXISTS wh.supplier
(
    id         UUID                     NOT NULL,
    name       VARCHAR(200)             NOT NULL,
    country    VARCHAR(60)              NOT NULL,
    phone      VARCHAR(40),
    is_active  BOOLEAN                  NOT NULL DEFAULT true,
    is_deleted BOOLEAN                  NOT NULL DEFAULT false,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_supplier PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS wh.warehouse
(
    id         UUID                     NOT NULL,
    code       VARCHAR(20)              NOT NULL,
    name       VARCHAR(200)             NOT NULL,
    city       VARCHAR(100)             NOT NULL,
    is_active  BOOLEAN                  NOT NULL DEFAULT true,
    is_deleted BOOLEAN                  NOT NULL DEFAULT false,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_warehouse PRIMARY KEY (id),
    CONSTRAINT uq_warehouse_code UNIQUE (code)
);

CREATE TABLE IF NOT EXISTS wh.product
(
    id                  UUID                     NOT NULL,
    sku                 VARCHAR(30)              NOT NULL,
    name                VARCHAR(255)             NOT NULL,
    category_id         UUID                     NOT NULL,
    primary_supplier_id UUID                     NOT NULL,
    unit                VARCHAR(10)              NOT NULL DEFAULT 'шт',
    unit_cost           NUMERIC(14, 4)           NOT NULL,
    list_price          NUMERIC(14, 4)           NOT NULL,
    is_active           BOOLEAN                  NOT NULL DEFAULT true,
    is_deleted          BOOLEAN                  NOT NULL DEFAULT false,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at          TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_product PRIMARY KEY (id),
    CONSTRAINT uq_product_sku UNIQUE (sku),
    CONSTRAINT ck_product_prices CHECK (unit_cost >= 0 AND list_price >= 0),
    CONSTRAINT fk_product_category FOREIGN KEY (category_id) REFERENCES wh.category (id),
    CONSTRAINT fk_product_supplier FOREIGN KEY (primary_supplier_id) REFERENCES wh.supplier (id)
);

-- Справочник типов движений. direction: +1 приход на склад, -1 расход со склада.
CREATE TABLE IF NOT EXISTS wh.movement_type
(
    id         UUID                     NOT NULL,
    code       VARCHAR(30)              NOT NULL,
    name       VARCHAR(100)             NOT NULL,
    direction  SMALLINT                 NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_movement_type PRIMARY KEY (id),
    CONSTRAINT uq_movement_type_code UNIQUE (code),
    CONSTRAINT ck_movement_type_direction CHECK (direction IN (-1, 1))
);

INSERT INTO wh.movement_type (id, code, name, direction)
VALUES ('00000000-0000-4000-8000-000000000001', 'RECEIPT', 'Поступление от поставщика', 1),
       ('00000000-0000-4000-8000-000000000002', 'SHIPMENT', 'Отгрузка клиенту', -1),
       ('00000000-0000-4000-8000-000000000003', 'TRANSFER_OUT', 'Перемещение: списание со склада-отправителя', -1),
       ('00000000-0000-4000-8000-000000000004', 'TRANSFER_IN', 'Перемещение: оприходование на склад-получатель', 1)
ON CONFLICT ON CONSTRAINT pk_movement_type DO NOTHING;


-- Документы: поступления / отгрузки / перемещения
CREATE TABLE IF NOT EXISTS wh.receipt
(
    id           UUID                     NOT NULL,
    doc_number   VARCHAR(30)              NOT NULL,
    supplier_id  UUID                     NOT NULL,
    warehouse_id UUID                     NOT NULL,
    receipt_ts   TIMESTAMP WITH TIME ZONE NOT NULL,
    status       VARCHAR(20)              NOT NULL DEFAULT 'POSTED',
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at   TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_receipt PRIMARY KEY (id),
    CONSTRAINT uq_receipt_doc_number UNIQUE (doc_number),
    CONSTRAINT fk_receipt_supplier FOREIGN KEY (supplier_id) REFERENCES wh.supplier (id),
    CONSTRAINT fk_receipt_warehouse FOREIGN KEY (warehouse_id) REFERENCES wh.warehouse (id)
);

CREATE TABLE IF NOT EXISTS wh.receipt_item
(
    id         UUID                     NOT NULL,
    receipt_id UUID                     NOT NULL,
    product_id UUID                     NOT NULL,
    quantity   NUMERIC(14, 3)           NOT NULL,
    unit_price NUMERIC(14, 4)           NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_receipt_item PRIMARY KEY (id),
    CONSTRAINT ck_receipt_item_quantity CHECK (quantity > 0),
    CONSTRAINT ck_receipt_item_price CHECK (unit_price >= 0),
    CONSTRAINT fk_receipt_item_receipt FOREIGN KEY (receipt_id) REFERENCES wh.receipt (id),
    CONSTRAINT fk_receipt_item_product FOREIGN KEY (product_id) REFERENCES wh.product (id)
);

CREATE TABLE IF NOT EXISTS wh.shipment
(
    id            UUID                     NOT NULL,
    doc_number    VARCHAR(30)              NOT NULL,
    warehouse_id  UUID                     NOT NULL,
    customer_name VARCHAR(200)             NOT NULL,
    shipment_ts   TIMESTAMP WITH TIME ZONE NOT NULL,
    status        VARCHAR(20)              NOT NULL DEFAULT 'POSTED',
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at    TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_shipment PRIMARY KEY (id),
    CONSTRAINT uq_shipment_doc_number UNIQUE (doc_number),
    CONSTRAINT fk_shipment_warehouse FOREIGN KEY (warehouse_id) REFERENCES wh.warehouse (id)
);

CREATE TABLE IF NOT EXISTS wh.shipment_item
(
    id          UUID                     NOT NULL,
    shipment_id UUID                     NOT NULL,
    product_id  UUID                     NOT NULL,
    quantity    NUMERIC(14, 3)           NOT NULL,
    unit_price  NUMERIC(14, 4)           NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at  TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_shipment_item PRIMARY KEY (id),
    CONSTRAINT ck_shipment_item_quantity CHECK (quantity > 0),
    CONSTRAINT ck_shipment_item_price CHECK (unit_price >= 0),
    CONSTRAINT fk_shipment_item_shipment FOREIGN KEY (shipment_id) REFERENCES wh.shipment (id),
    CONSTRAINT fk_shipment_item_product FOREIGN KEY (product_id) REFERENCES wh.product (id)
);

CREATE TABLE IF NOT EXISTS wh.transfer
(
    id                UUID                     NOT NULL,
    doc_number        VARCHAR(30)              NOT NULL,
    from_warehouse_id UUID                     NOT NULL,
    to_warehouse_id   UUID                     NOT NULL,
    transfer_ts       TIMESTAMP WITH TIME ZONE NOT NULL,
    status            VARCHAR(20)              NOT NULL DEFAULT 'POSTED',
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at        TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_transfer PRIMARY KEY (id),
    CONSTRAINT uq_transfer_doc_number UNIQUE (doc_number),
    CONSTRAINT ck_transfer_diff_warehouse CHECK (from_warehouse_id <> to_warehouse_id),
    CONSTRAINT fk_transfer_from_warehouse FOREIGN KEY (from_warehouse_id) REFERENCES wh.warehouse (id),
    CONSTRAINT fk_transfer_to_warehouse FOREIGN KEY (to_warehouse_id) REFERENCES wh.warehouse (id)
);

CREATE TABLE IF NOT EXISTS wh.transfer_item
(
    id          UUID                     NOT NULL,
    transfer_id UUID                     NOT NULL,
    product_id  UUID                     NOT NULL,
    quantity    NUMERIC(14, 3)           NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at  TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_transfer_item PRIMARY KEY (id),
    CONSTRAINT ck_transfer_item_quantity CHECK (quantity > 0),
    CONSTRAINT fk_transfer_item_transfer FOREIGN KEY (transfer_id) REFERENCES wh.transfer (id),
    CONSTRAINT fk_transfer_item_product FOREIGN KEY (product_id) REFERENCES wh.product (id)
);


-- Движения товара.
CREATE TABLE IF NOT EXISTS wh.stock_movement
(
    id                        UUID                     NOT NULL,
    product_id                UUID                     NOT NULL,
    warehouse_id              UUID                     NOT NULL,
    counterparty_warehouse_id UUID,
    supplier_id               UUID,
    movement_type_id          UUID                     NOT NULL,
    quantity                  NUMERIC(14, 3),
    unit_price                NUMERIC(14, 4),
    movement_ts               TIMESTAMP WITH TIME ZONE NOT NULL,
    doc_type                  VARCHAR(20),
    doc_id                    UUID,
    doc_line_id               UUID,
    created_at                TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at                TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_stock_movement PRIMARY KEY (id),
    CONSTRAINT fk_stock_movement_product FOREIGN KEY (product_id) REFERENCES wh.product (id),
    CONSTRAINT fk_stock_movement_warehouse FOREIGN KEY (warehouse_id) REFERENCES wh.warehouse (id),
    CONSTRAINT fk_stock_movement_counterparty FOREIGN KEY (counterparty_warehouse_id) REFERENCES wh.warehouse (id),
    CONSTRAINT fk_stock_movement_supplier FOREIGN KEY (supplier_id) REFERENCES wh.supplier (id),
    CONSTRAINT fk_stock_movement_type FOREIGN KEY (movement_type_id) REFERENCES wh.movement_type (id)
);

-- Текущие остатки.
CREATE TABLE IF NOT EXISTS wh.stock_balance
(
    id               UUID                     NOT NULL,
    warehouse_id     UUID                     NOT NULL,
    product_id       UUID                     NOT NULL,
    quantity_on_hand NUMERIC(14, 3)           NOT NULL DEFAULT 0,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at       TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_stock_balance PRIMARY KEY (id),
    CONSTRAINT uq_stock_balance_warehouse_product UNIQUE (warehouse_id, product_id),
    CONSTRAINT ck_stock_balance_quantity CHECK (quantity_on_hand >= 0),
    CONSTRAINT fk_stock_balance_warehouse FOREIGN KEY (warehouse_id) REFERENCES wh.warehouse (id),
    CONSTRAINT fk_stock_balance_product FOREIGN KEY (product_id) REFERENCES wh.product (id)
);

-- Служебное состояние генератора
CREATE TABLE IF NOT EXISTS wh.generator_state
(
    key   VARCHAR(50)  NOT NULL,
    value VARCHAR(200) NOT NULL,

    CONSTRAINT pk_generator_state PRIMARY KEY (key)
);

-- Журнал внедрённых «грязных» движений (шаг DIRTY): для демонстрации и сверки.
CREATE TABLE IF NOT EXISTS wh.generator_dirty
(
    movement_id UUID                     NOT NULL,
    kind        VARCHAR(40)              NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),

    CONSTRAINT pk_generator_dirty PRIMARY KEY (movement_id)
);


-- Индексы для инкрементальной выгрузки ETL (по моменту последнего изменения строки).
CREATE INDEX IF NOT EXISTS ix_category_changed ON wh.category ((COALESCE(updated_at, created_at)));
CREATE INDEX IF NOT EXISTS ix_supplier_changed ON wh.supplier ((COALESCE(updated_at, created_at)));
CREATE INDEX IF NOT EXISTS ix_warehouse_changed ON wh.warehouse ((COALESCE(updated_at, created_at)));
CREATE INDEX IF NOT EXISTS ix_product_changed ON wh.product ((COALESCE(updated_at, created_at)));
CREATE INDEX IF NOT EXISTS ix_stock_movement_changed ON wh.stock_movement ((COALESCE(updated_at, created_at)));


-- Триггеры updated_at на всех таблицах, где он есть
DO
$$
    DECLARE
        t text;
    BEGIN
        FOREACH t IN ARRAY ARRAY ['category','supplier','warehouse','product','movement_type',
            'receipt','receipt_item','shipment','shipment_item',
            'transfer','transfer_item','stock_movement','stock_balance']
            LOOP
                EXECUTE format('DROP TRIGGER IF EXISTS trg_%1$s_updated_at ON wh.%1$I', t);
                EXECUTE format('CREATE TRIGGER trg_%1$s_updated_at BEFORE UPDATE ON wh.%1$I '
                                   'FOR EACH ROW EXECUTE FUNCTION wh.set_updated_at()', t);
            END LOOP;
    END
$$;
