package com.andrew.fintrack;

import java.util.Arrays;
import java.util.List;

/**
 * Fixed base categories shared by Android, the server migration and the PC
 * client. UUIDs are UUIDv5(DNS, "fintrack:category:<type>:<name>") so every
 * device seeds the same rows and sync does not create duplicates.
 */
public final class CategorySeed {
    public static final String[] ICONS = {
            "🍔", "🛒", "🚌", "🚕", "🏠", "🔁", "🛍", "🎬",
            "💊", "🎓", "💳", "📦", "💼", "💻", "🎁", "↩",
            "☕", "🍽", "✈️", "🐾", "🎵", "🏋️"
    };

    public static final String[] COLORS = {
            "#566935", "#AE4A3E", "#3B5BDB", "#7048E8",
            "#E67700", "#0C8599", "#868E96", "#D6336C"
    };

    private CategorySeed() {
    }

    public static final class Seed {
        public final String uuid;
        public final String name;
        public final String type;
        public final String icon;
        public final String color;
        public final int sortOrder;

        Seed(String uuid, String name, String type, String icon, String color, int sortOrder) {
            this.uuid = uuid;
            this.name = name;
            this.type = type;
            this.icon = icon;
            this.color = color;
            this.sortOrder = sortOrder;
        }
    }

    public static final List<Seed> ALL = Arrays.asList(
            new Seed("b2aa69c6-86d6-5b88-bd9e-544ec8423ae0", "Еда", "expense", "🍔", "#E67700", 0),
            new Seed("d59d0dc0-9a0c-5b3d-b887-19aea4eff89d", "Продукты", "expense", "🛒", "#0C8599", 1),
            new Seed("423412b3-c778-5ebc-a0f4-c1737c8ba05a", "Транспорт", "expense", "🚌", "#3B5BDB", 2),
            new Seed("435bca57-b70e-5ff8-88de-5fcc5f0ed8c8", "Такси", "expense", "🚕", "#E67700", 3),
            new Seed("d25b8fc8-a619-5ac0-93a7-7e8b0daf4834", "Жильё", "expense", "🏠", "#566935", 4),
            new Seed("bde756ca-c731-5500-ae30-f39de53214c8", "Подписки", "expense", "🔁", "#7048E8", 5),
            new Seed("e0f87cbd-8220-5586-8a29-035d0edda278", "Покупки", "expense", "🛍", "#D6336C", 6),
            new Seed("40251896-0f6a-5306-837d-e948b89014ba", "Развлечения", "expense", "🎬", "#AE4A3E", 7),
            new Seed("ca93ebcb-486f-538b-9e9a-2073b883eabc", "Здоровье", "expense", "💊", "#0C8599", 8),
            new Seed("93123565-ec32-5958-aef2-1d7327004154", "Образование", "expense", "🎓", "#3B5BDB", 9),
            new Seed("936b7305-d619-5fc9-b7e6-3c49a2cdef59", "Кредитная карта", "expense", "💳", "#AE4A3E", 10),
            new Seed("35ecc3e3-b28a-5f4b-a510-662f0135b221", "Другое", "expense", "📦", "#868E96", 11),
            new Seed("40b5a520-d537-596b-875f-64734781c48c", "Зарплата", "income", "💼", "#566935", 0),
            new Seed("f99dfb45-4e81-5b9c-a8b5-28a1e776f76a", "Стипендия", "income", "🎓", "#3B5BDB", 1),
            new Seed("11a6242b-52e5-5b3c-923e-3a291a844411", "Подработка", "income", "💻", "#0C8599", 2),
            new Seed("bfc5de25-560b-572c-8621-d76849206509", "Подарок", "income", "🎁", "#D6336C", 3),
            new Seed("41fcb286-ddde-5d1f-a0ba-fcd046e72dc3", "Возврат", "income", "↩", "#E67700", 4),
            new Seed("e28229cb-97b5-5a6f-a7cf-91925710bdb3", "Другое", "income", "📦", "#868E96", 5)
    );
}
