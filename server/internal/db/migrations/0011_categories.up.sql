-- 0011_categories.up.sql
-- User-defined expense/income categories with soft delete and sync metadata.
-- Base categories are seeded once for the single seeded user; deleted rows are
-- tombstones and are never re-created by the application or by sync.

CREATE TABLE categories (
    id          UUID PRIMARY KEY,
    user_id     UUID NOT NULL REFERENCES users(id),
    name        TEXT NOT NULL,
    type        TEXT NOT NULL CHECK (type IN ('expense', 'income')),
    icon        TEXT NULL,
    color       TEXT NULL,
    sort_order  INT NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ NULL,
    revision    BIGINT NOT NULL DEFAULT 1
);

CREATE UNIQUE INDEX uq_categories_user_type_name
    ON categories (user_id, lower(name), type)
    WHERE deleted_at IS NULL;
CREATE INDEX idx_categories_user_type
    ON categories (user_id, type, deleted_at, sort_order);

INSERT INTO categories (id, user_id, name, type, icon, color, sort_order)
VALUES
    ('b2aa69c6-86d6-5b88-bd9e-544ec8423ae0', '00000000-0000-0000-0000-000000000001', 'Еда',              'expense', '🍔', '#E67700', 0),
    ('d59d0dc0-9a0c-5b3d-b887-19aea4eff89d', '00000000-0000-0000-0000-000000000001', 'Продукты',         'expense', '🛒', '#0C8599', 1),
    ('423412b3-c778-5ebc-a0f4-c1737c8ba05a', '00000000-0000-0000-0000-000000000001', 'Транспорт',        'expense', '🚌', '#3B5BDB', 2),
    ('435bca57-b70e-5ff8-88de-5fcc5f0ed8c8', '00000000-0000-0000-0000-000000000001', 'Такси',            'expense', '🚕', '#E67700', 3),
    ('d25b8fc8-a619-5ac0-93a7-7e8b0daf4834', '00000000-0000-0000-0000-000000000001', 'Жильё',            'expense', '🏠', '#566935', 4),
    ('bde756ca-c731-5500-ae30-f39de53214c8', '00000000-0000-0000-0000-000000000001', 'Подписки',         'expense', '🔁', '#7048E8', 5),
    ('e0f87cbd-8220-5586-8a29-035d0edda278', '00000000-0000-0000-0000-000000000001', 'Покупки',          'expense', '🛍', '#D6336C', 6),
    ('40251896-0f6a-5306-837d-e948b89014ba', '00000000-0000-0000-0000-000000000001', 'Развлечения',      'expense', '🎬', '#AE4A3E', 7),
    ('ca93ebcb-486f-538b-9e9a-2073b883eabc', '00000000-0000-0000-0000-000000000001', 'Здоровье',         'expense', '💊', '#0C8599', 8),
    ('93123565-ec32-5958-aef2-1d7327004154', '00000000-0000-0000-0000-000000000001', 'Образование',      'expense', '🎓', '#3B5BDB', 9),
    ('936b7305-d619-5fc9-b7e6-3c49a2cdef59', '00000000-0000-0000-0000-000000000001', 'Кредитная карта',  'expense', '💳', '#AE4A3E', 10),
    ('35ecc3e3-b28a-5f4b-a510-662f0135b221', '00000000-0000-0000-0000-000000000001', 'Другое',           'expense', '📦', '#868E96', 11),
    ('40b5a520-d537-596b-875f-64734781c48c', '00000000-0000-0000-0000-000000000001', 'Зарплата',         'income',  '💼', '#566935', 0),
    ('f99dfb45-4e81-5b9c-a8b5-28a1e776f76a', '00000000-0000-0000-0000-000000000001', 'Стипендия',        'income',  '🎓', '#3B5BDB', 1),
    ('11a6242b-52e5-5b3c-923e-3a291a844411', '00000000-0000-0000-0000-000000000001', 'Подработка',       'income',  '💻', '#0C8599', 2),
    ('bfc5de25-560b-572c-8621-d76849206509', '00000000-0000-0000-0000-000000000001', 'Подарок',          'income',  '🎁', '#D6336C', 3),
    ('41fcb286-ddde-5d1f-a0ba-fcd046e72dc3', '00000000-0000-0000-0000-000000000001', 'Возврат',          'income',  '↩', '#E67700', 4),
    ('e28229cb-97b5-5a6f-a7cf-91925710bdb3', '00000000-0000-0000-0000-000000000001', 'Другое',           'income',  '📦', '#868E96', 5)
ON CONFLICT (id) DO NOTHING;
