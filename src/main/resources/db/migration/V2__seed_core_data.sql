-- Fresh.in Core Reference Seed Data (Roles, Markets, Categories, Subcategories, Store Settings)
-- No fake customer accounts, sample orders, or hardcoded passwords are inserted here.

INSERT INTO roles (name, description)
SELECT 'CUSTOMER', 'Retail marketplace customer'
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE name = 'CUSTOMER');

INSERT INTO roles (name, description)
SELECT 'ADMIN', 'Marketplace operations administrator'
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE name = 'ADMIN');

INSERT INTO markets (code, name, label, hub_name, city, state, pincode, active, hub, created_at, updated_at)
SELECT 'HYD', 'Hyderabad', 'Hyderabad, Telangana', 'Gudimalkapur & Bowenpally Mandi', 'Hyderabad', 'Telangana', '500009', TRUE, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM markets WHERE code = 'HYD');

INSERT INTO markets (code, name, label, hub_name, city, state, pincode, active, hub, created_at, updated_at)
SELECT 'BLR', 'Bengaluru', 'Bengaluru, Karnataka', 'KR Market & Yeshwanthpur Hub', 'Bengaluru', 'Karnataka', '560002', TRUE, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM markets WHERE code = 'BLR');

INSERT INTO markets (code, name, label, hub_name, city, state, pincode, active, hub, created_at, updated_at)
SELECT 'MUM', 'Mumbai', 'Mumbai, Maharashtra', 'Vashi APMC Market', 'Mumbai', 'Maharashtra', '400703', TRUE, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM markets WHERE code = 'MUM');

INSERT INTO markets (code, name, label, hub_name, city, state, pincode, active, hub, created_at, updated_at)
SELECT 'DEL', 'New Delhi', 'New Delhi, Delhi', 'Azadpur Wholesale Mandi', 'New Delhi', 'Delhi', '110033', TRUE, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM markets WHERE code = 'DEL');

INSERT INTO markets (code, name, label, hub_name, city, state, pincode, active, hub, created_at, updated_at)
SELECT 'CHN', 'Chennai', 'Chennai, Tamil Nadu', 'Koyambedu Produce Market', 'Chennai', 'Tamil Nadu', '600092', TRUE, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM markets WHERE code = 'CHN');

INSERT INTO store_settings (store_name, support_email, support_phone, free_delivery_threshold, standard_delivery_fee, same_day_cutoff_hour, created_at, updated_at)
SELECT 'Fresh.in', 'support@fresh.in', '1800-120-3456', 299.00, 39.00, 14, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM store_settings);

INSERT INTO categories (name, group_name, description, enabled, created_at, updated_at)
SELECT 'Fruits', 'Fresh Produce', 'Farm-fresh seasonal, organic, and imported fruits', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = 'Fruits');

INSERT INTO categories (name, group_name, description, enabled, created_at, updated_at)
SELECT 'Vegetables', 'Fresh Produce', 'Daily harvested vegetables, leafy greens, and herbs', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = 'Vegetables');

INSERT INTO categories (name, group_name, description, enabled, created_at, updated_at)
SELECT 'Dry Fruits', 'Pantry & Nutrition', 'Premium hand-picked nuts, berries, and dates', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = 'Dry Fruits');

INSERT INTO categories (name, group_name, description, enabled, created_at, updated_at)
SELECT 'Combos', 'Value Packs', 'Curated family fruit and vegetable value baskets', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = 'Combos');

INSERT INTO subcategories (name, description, enabled, category_id, created_at, updated_at)
SELECT 'Seasonal Fruits', 'Peak harvest local fruits', TRUE, c.id, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM categories c
WHERE c.name = 'Fruits'
  AND NOT EXISTS (SELECT 1 FROM subcategories s WHERE s.category_id = c.id AND s.name = 'Seasonal Fruits');

INSERT INTO subcategories (name, description, enabled, category_id, created_at, updated_at)
SELECT 'Organic Fruits', 'Certified organic orchard fruits', TRUE, c.id, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM categories c
WHERE c.name = 'Fruits'
  AND NOT EXISTS (SELECT 1 FROM subcategories s WHERE s.category_id = c.id AND s.name = 'Organic Fruits');

INSERT INTO subcategories (name, description, enabled, category_id, created_at, updated_at)
SELECT 'Imported Fruits', 'Select imported specialty fruits', TRUE, c.id, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM categories c
WHERE c.name = 'Fruits'
  AND NOT EXISTS (SELECT 1 FROM subcategories s WHERE s.category_id = c.id AND s.name = 'Imported Fruits');

INSERT INTO subcategories (name, description, enabled, category_id, created_at, updated_at)
SELECT 'Leafy Greens', 'Fresh crisp spinach, coriander, and herbs', TRUE, c.id, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM categories c
WHERE c.name = 'Vegetables'
  AND NOT EXISTS (SELECT 1 FROM subcategories s WHERE s.category_id = c.id AND s.name = 'Leafy Greens');

INSERT INTO subcategories (name, description, enabled, category_id, created_at, updated_at)
SELECT 'Organic Vegetables', 'Chemical-free organically grown vegetables', TRUE, c.id, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM categories c
WHERE c.name = 'Vegetables'
  AND NOT EXISTS (SELECT 1 FROM subcategories s WHERE s.category_id = c.id AND s.name = 'Organic Vegetables');

INSERT INTO subcategories (name, description, enabled, category_id, created_at, updated_at)
SELECT 'Root & Daily Staples', 'Potatoes, onions, tomatoes, and daily essentials', TRUE, c.id, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM categories c
WHERE c.name = 'Vegetables'
  AND NOT EXISTS (SELECT 1 FROM subcategories s WHERE s.category_id = c.id AND s.name = 'Root & Daily Staples');

INSERT INTO subcategories (name, description, enabled, category_id, created_at, updated_at)
SELECT 'Nuts & Dates', 'Almonds, cashews, pistachios, and Medjool dates', TRUE, c.id, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM categories c
WHERE c.name = 'Dry Fruits'
  AND NOT EXISTS (SELECT 1 FROM subcategories s WHERE s.category_id = c.id AND s.name = 'Nuts & Dates');

INSERT INTO subcategories (name, description, enabled, category_id, created_at, updated_at)
SELECT 'Family Baskets', 'Weekly balanced produce bundles', TRUE, c.id, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM categories c
WHERE c.name = 'Combos'
  AND NOT EXISTS (SELECT 1 FROM subcategories s WHERE s.category_id = c.id AND s.name = 'Family Baskets');
