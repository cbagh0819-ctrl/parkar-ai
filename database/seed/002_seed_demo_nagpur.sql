-- PARKAR AI — Nagpur Development Seed Data (CLEARLY LABELLED DEMO FIXTURES)
-- Never treat demo records as official Nagpur Municipal Corporation traffic orders.

INSERT INTO cities (id, name, state, center_lat, center_lng, center_geom, is_demo_data)
VALUES ('nagpur', 'Nagpur', 'Maharashtra', 21.1436, 79.0808, ST_SetSRID(ST_MakePoint(79.0808, 21.1436), 4326), TRUE)
ON CONFLICT (id) DO NOTHING;

INSERT INTO lane_entrances (id, city_id, corridor, name, lat, lng, geom, heading_deg, lane_width_m, description, is_demo_data)
VALUES
  ('ent_modi_1', 'nagpur', 'Sitabuldi', 'Modi Lane No. 1 Entrance', 21.1437, 79.0811, ST_SetSRID(ST_MakePoint(79.0811, 21.1437), 4326), 78.0, 6.2, 'Side lane entrance off Sitabuldi Main Rd (Demo)', TRUE),
  ('ent_modi_2', 'nagpur', 'Sitabuldi', 'Modi Lane No. 2 Entrance', 21.1430, 79.0812, ST_SetSRID(ST_MakePoint(79.0812, 21.1430), 4326), 85.0, 6.8, 'Cross lane pocket behind Tilak Statue (Demo)', TRUE),
  ('ent_abhyankar_3', 'nagpur', 'Sitabuldi', 'Abhyankar Galli 3 Entry', 21.1445, 79.0802, ST_SetSRID(ST_MakePoint(79.0802, 21.1445), 4326), 268.0, 3.4, 'Narrow two-wheeler/cycle alley (Demo)', TRUE),
  ('ent_unverified_alley', 'nagpur', 'Sitabuldi', 'Market Cutout (UNVERIFIED)', 21.1441, 79.0809, ST_SetSRID(ST_MakePoint(79.0809, 21.1441), 4326), 15.0, 5.2, 'Unverified side alley (Demo)', TRUE),
  ('ent_khare_2', 'nagpur', 'Dharampeth', 'Khare Town Lane No. 2 Entry', 21.1401, 79.0627, ST_SetSRID(ST_MakePoint(79.0627, 21.1401), 4326), 110.0, 6.0, 'Off West High Court Rd (Demo)', TRUE),
  ('ent_shivaji_4', 'nagpur', 'Dharampeth', 'Shivaji Nagar Lane 4 Entry', 21.1414, 79.0616, ST_SetSRID(ST_MakePoint(79.0616, 21.1414), 4326), 295.0, 6.5, 'Residential-commercial pocket (Demo)', TRUE),
  ('ent_mount_rear', 'nagpur', 'Sadar', 'Mount Rd Rear Service Entry', 21.1588, 79.0791, ST_SetSRID(ST_MakePoint(79.0791, 21.1588), 4326), 62.0, 6.4, 'Service lane off Mount Rd (Demo)', TRUE),
  ('ent_kingsway_p', 'nagpur', 'Sadar', 'Kingsway Side Pocket Entry', 21.1576, 79.0794, ST_SetSRID(ST_MakePoint(79.0794, 21.1576), 4326), 108.0, 7.2, 'Near Liberty Cinema (Demo)', TRUE)
ON CONFLICT (id) DO NOTHING;

INSERT INTO parking_zones (id, entrance_id, city_id, corridor, name, lat, lng, geom, walk_back_minutes, total_capacity, reported_occupied, reported_available, data_source, fee_label, has_lighting_cctv, is_demo_fixture)
VALUES
  ('pkt_modi_1', 'ent_modi_1', 'nagpur', 'Sitabuldi', 'Modi Lane No. 1 Side Bay (DEMO)', 21.1439, 79.0822, ST_SetSRID(ST_MakePoint(79.0822, 21.1439), 4326), 1, 10, 5, 5, 'DEMO_FIXTURE', 'Demo Free Bay', TRUE, TRUE),
  ('pkt_modi_2', 'ent_modi_2', 'nagpur', 'Sitabuldi', 'Modi Lane No. 2 Bay (DEMO)', 21.1431, 79.0825, ST_SetSRID(ST_MakePoint(79.0825, 21.1431), 4326), 2, 12, 6, 6, 'DEMO_FIXTURE', 'Demo Free Bay', TRUE, TRUE),
  ('pkt_abhyankar_2w', 'ent_abhyankar_3', 'nagpur', 'Sitabuldi', 'Abhyankar Galli 3 — 2W Pocket (DEMO)', 21.1446, 79.0794, ST_SetSRID(ST_MakePoint(79.0794, 21.1446), 4326), 2, 20, 7, 13, 'DEMO_FIXTURE', '2W / Cycle Only', TRUE, TRUE),
  ('pkt_unverified_alley', 'ent_unverified_alley', 'nagpur', 'Sitabuldi', 'Market Cutout Alley — UNVERIFIED', 21.1442, 79.0810, ST_SetSRID(ST_MakePoint(79.0810, 21.1442), 4326), 1, NULL, 0, 0, 'UNVERIFIED', 'Unverified', FALSE, TRUE),
  ('pkt_khare_2', 'ent_khare_2', 'nagpur', 'Dharampeth', 'Khare Town Lane No. 2 Bay (DEMO)', 21.1398, 79.0634, ST_SetSRID(ST_MakePoint(79.0634, 21.1398), 4326), 1, 9, 4, 5, 'DEMO_FIXTURE', 'Demo Free Bay', TRUE, TRUE),
  ('pkt_shivaji_4', 'ent_shivaji_4', 'nagpur', 'Dharampeth', 'Shivaji Nagar Lane 4 (DEMO)', 21.1415, 79.0612, ST_SetSRID(ST_MakePoint(79.0612, 21.1415), 4326), 2, 11, 5, 6, 'DEMO_FIXTURE', 'Demo Free Bay', TRUE, TRUE),
  ('pkt_mount_rear', 'ent_mount_rear', 'nagpur', 'Sadar', 'Mount Rd Rear Service Bay (DEMO)', 21.1591, 79.0799, ST_SetSRID(ST_MakePoint(79.0799, 21.1591), 4326), 1, 10, 4, 6, 'DEMO_FIXTURE', 'Demo Free Bay', TRUE, TRUE),
  ('pkt_kingsway_p', 'ent_kingsway_p', 'nagpur', 'Sadar', 'Kingsway Side Pocket (DEMO)', 21.1574, 79.0804, ST_SetSRID(ST_MakePoint(79.0804, 21.1574), 4326), 2, 14, 7, 7, 'DEMO_FIXTURE', 'Demo Paid', TRUE, TRUE)
ON CONFLICT (id) DO NOTHING;

INSERT INTO parking_rules (zone_id, city_id, is_legally_verified, is_explicit_no_parking, is_blocked, permitted_start_hour, permitted_end_hour, restrictions, authority_source, last_verified_at, rule_expires_at)
VALUES
  ('pkt_modi_1', 'nagpur', TRUE, FALSE, FALSE, 0, 24, 'Marked curb bay (Demo)', 'DEMO_NMC_FIXTURE', NOW(), NOW() + INTERVAL '90 days'),
  ('pkt_modi_2', 'nagpur', TRUE, FALSE, FALSE, 0, 24, 'Marked curb bay (Demo)', 'DEMO_NMC_FIXTURE', NOW(), NOW() + INTERVAL '90 days'),
  ('pkt_abhyankar_2w', 'nagpur', TRUE, FALSE, FALSE, 0, 24, 'Two-Wheeler & Bicycle only (Demo)', 'DEMO_NMC_FIXTURE', NOW(), NOW() + INTERVAL '90 days'),
  ('pkt_unverified_alley', 'nagpur', FALSE, FALSE, FALSE, 0, 24, 'Unverified municipal status', 'NONE_UNVERIFIED', NULL, NULL),
  ('pkt_khare_2', 'nagpur', TRUE, FALSE, FALSE, 0, 24, 'Marked curb bay (Demo)', 'DEMO_NMC_FIXTURE', NOW(), NOW() + INTERVAL '90 days'),
  ('pkt_shivaji_4', 'nagpur', TRUE, FALSE, FALSE, 6, 22, 'Daytime parking 06:00-22:00 (Demo)', 'DEMO_NMC_FIXTURE', NOW(), NOW() + INTERVAL '90 days'),
  ('pkt_mount_rear', 'nagpur', TRUE, FALSE, FALSE, 0, 24, 'Service lane parking (Demo)', 'DEMO_NMC_FIXTURE', NOW(), NOW() + INTERVAL '90 days'),
  ('pkt_kingsway_p', 'nagpur', TRUE, FALSE, FALSE, 0, 24, 'Designated pocket (Demo)', 'DEMO_NMC_FIXTURE', NOW(), NOW() + INTERVAL '90 days')
ON CONFLICT (zone_id) DO NOTHING;
