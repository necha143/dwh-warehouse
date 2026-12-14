package ru.itmo.dwh.service.generator;

import java.util.Random;

/** Словари и генераторы названий (категории, товары, поставщики, склады, клиенты). */
final class Names {

    private Names() {
    }

    // Пары: категория (мн. число) и единичный товар
    private static final String[][] CATEGORIES = {
            {"Смартфоны", "Смартфон"}, {"Ноутбуки", "Ноутбук"}, {"Планшеты", "Планшет"},
            {"Телевизоры", "Телевизор"}, {"Наушники", "Наушники"}, {"Аксессуары для телефонов", "Аксессуар"},
            {"Бытовая техника", "Прибор"}, {"Кухонная техника", "Кухонный прибор"}, {"Игровые консоли", "Консоль"},
            {"Умный дом", "Датчик"}, {"Фототехника", "Камера"}, {"Сетевое оборудование", "Маршрутизатор"},
            {"Комплектующие ПК", "Комплектующее"}, {"Периферия", "Периферийное устройство"}, {"Мониторы", "Монитор"},
            {"Автоэлектроника", "Видеорегистратор"}, {"Спорт и фитнес", "Тренажёр"}, {"Инструменты", "Инструмент"},
            {"Освещение", "Светильник"}, {"Хозяйственные товары", "Набор"}, {"Канцелярия", "Набор канцтоваров"},
            {"Детские товары", "Игрушка"}, {"Садовый инвентарь", "Садовый инструмент"}, {"Автотовары", "Автотовар"}
    };

    private static final String[] BRANDS = {
            "Aurora", "Nordic", "VertexPro", "Lumen", "Kronos", "Zenit", "Orbit", "Pulsar",
            "Vega", "Titan", "Helios", "Atlas", "Quanta", "Nimbus", "Stellar", "Ferro"
    };

    private static final String[] SUPPLIER_ADJ = {
            "Северный", "Восточный", "Альфа", "Омега", "Прогресс", "Вектор", "Горизонт", "Сигма",
            "Эталон", "Меридиан", "Орион", "Стратегия", "Континент", "Магистраль", "Рубикон"
    };
    private static final String[] SUPPLIER_NOUN = {
            "Трейд", "Снаб", "Логистик", "Импорт", "Групп", "Поставка", "Опт", "Сервис"
    };
    private static final String[] COUNTRIES = {"Россия", "Китай", "Германия", "Турция", "Польша", "Казахстан"};
    private static final String[] CITIES = {
            "Москва", "Санкт-Петербург", "Екатеринбург", "Новосибирск", "Казань", "Краснодар", "Самара", "Нижний Новгород"
    };
    private static final String[] SURNAMES = {
            "Иванов", "Петров", "Сидоров", "Кузнецов", "Смирнов", "Попов", "Васильев", "Морозов", "Волков", "Лебедев"
    };

    static String categoryName(int index) {
        if (index < CATEGORIES.length) {
            return CATEGORIES[index][0];
        }
        return "Категория " + (index + 1);
    }

    static String categorySingle(int index) {
        return index < CATEGORIES.length ? CATEGORIES[index][1] : "Товар";
    }

    static String productName(int categoryIndex, Random rnd, int serial) {
        String brand = BRANDS[rnd.nextInt(BRANDS.length)];
        char series = (char) ('A' + rnd.nextInt(8));
        int model = 100 + rnd.nextInt(900);
        return categorySingle(categoryIndex) + " " + brand + " " + series + model + " #" + serial;
    }

    static String supplierName(int index) {
        int combos = SUPPLIER_ADJ.length * SUPPLIER_NOUN.length;
        String base = "ООО «" + SUPPLIER_ADJ[index % SUPPLIER_ADJ.length]
                + SUPPLIER_NOUN[(index / SUPPLIER_ADJ.length) % SUPPLIER_NOUN.length] + "»";
        return index < combos ? base : base + " " + (index / combos + 1);
    }

    static String country(Random rnd) {
        return COUNTRIES[rnd.nextInt(COUNTRIES.length)];
    }

    static String phone(Random rnd) {
        return String.format("+7 9%02d %03d-%02d-%02d", rnd.nextInt(100), rnd.nextInt(1000), rnd.nextInt(100), rnd.nextInt(100));
    }

    static String city(int index) {
        return CITIES[index % CITIES.length];
    }

    static String warehouseName(int index) {
        return "Склад " + city(index) + (index >= CITIES.length ? " " + (index / CITIES.length + 1) : "");
    }

    static String customer(Random rnd) {
        int kind = rnd.nextInt(3);
        String surname = SURNAMES[rnd.nextInt(SURNAMES.length)];
        return switch (kind) {
            case 0 -> "ИП " + surname + " " + (char) ('А' + rnd.nextInt(20)) + ".";
            case 1 -> "ООО «" + SUPPLIER_ADJ[rnd.nextInt(SUPPLIER_ADJ.length)] + "-" + (1 + rnd.nextInt(99)) + "»";
            default -> "АО «" + SUPPLIER_NOUN[rnd.nextInt(SUPPLIER_NOUN.length)] + " " + surname + "»";
        };
    }
}
