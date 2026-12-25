-- Hyper eSports: Idempotent Test Tournament Configuration & Neutral FAQs
-- Updates the EXISTING two Garena Free Fire Draft tournament records IN PLACE (never duplicates).
-- Both tournaments stay in status = 'draft' and are flagged is_test_data = true so they never
-- accidentally publish incomplete test tournaments to production users.
-- Zero fake user accounts, zero fake payments, zero fake real-money transactions.

-- ---------------------------------------------------------------------------
-- 1. Update Tournament 1: Free Fire Battle Royale (Squad) — Test Draft
--    Existing ID: 44976f0e-78b3-48d6-aa37-0b6f20fa1790
-- ---------------------------------------------------------------------------
UPDATE public.tournaments
SET
  category = 'Battle Royale',
  special_format = 'standard',
  match_rule = 'normal',
  status = 'draft',
  is_test_data = true,
  is_featured = false,
  is_recommended = false,
  image_key = 'ff_br_squad',
  map_name = 'Bermuda',
  entry_fee = 50.00,
  prize_pool = 2500.00,
  max_slots = 12,
  starts_at = '2027-01-15T14:30:00Z'::timestamptz,
  registration_deadline = '2027-01-15T13:30:00Z'::timestamptz,
  description = '[TEST DATA] Sample Garena Free Fire Battle Royale Squad tournament configuration for backend workflow verification. Kept in Draft until reviewed and published via the Admin Panel.',
  rules = jsonb_build_array(
    'Sample rule configuration for test verification only — not official Garena tournament rules.',
    'All registered players must enter with their exact profile Free Fire UID and IGN.',
    'Emulators, scripts, third-party tools, and account sharing are prohibited.',
    'Sample scoring format: placement points combined with elimination points across scheduled matches.',
    'Room credentials are revealed strictly to verified registered participants prior to match start.'
  ),
  prize_distribution = jsonb_build_array(
    jsonb_build_object('place', '1st Place (Sample)', 'reward', 1200),
    jsonb_build_object('place', '2nd Place (Sample)', 'reward', 700),
    jsonb_build_object('place', '3rd Place (Sample)', 'reward', 400),
    jsonb_build_object('place', 'Top Eliminator (Sample)', 'reward', 200)
  ),
  updated_at = now()
WHERE slug = 'ff-battle-royale-squad';

-- Match Structure for Tournament 1 (Qualifier Round + Grand Final)
INSERT INTO public.matches (
  tournament_id, round_number, match_number, stage_label, title, map_name, scheduled_at, status, is_room_published
)
SELECT t.id, v.round_number, v.match_number, v.stage_label, v.title, v.map_name, v.scheduled_at, 'scheduled', false
FROM public.tournaments t
CROSS JOIN (
  VALUES
    (1, 1, 'Qualifier', 'BR Squad — Match 1 (Qualifier)', 'Bermuda', '2027-01-15T14:30:00Z'::timestamptz),
    (1, 2, 'Qualifier', 'BR Squad — Match 2 (Qualifier)', 'Purgatory', '2027-01-15T15:15:00Z'::timestamptz),
    (2, 1, 'Final', 'BR Squad — Grand Final', 'Bermuda', '2027-01-15T16:00:00Z'::timestamptz)
) AS v(round_number, match_number, stage_label, title, map_name, scheduled_at)
WHERE t.slug = 'ff-battle-royale-squad'
ON CONFLICT (tournament_id, round_number, match_number) DO NOTHING;

-- ---------------------------------------------------------------------------
-- 2. Update Tournament 2: Free Fire Classic Clash Squad (4v4) — Test Draft
--    Existing ID: bfa5fcb2-b15f-468a-9a0d-68768ddb1c9a
-- ---------------------------------------------------------------------------
UPDATE public.tournaments
SET
  category = 'Classic Clash Squad',
  team_format = '4v4',
  special_format = 'standard',
  match_rule = 'normal',
  status = 'draft',
  is_test_data = true,
  is_featured = false,
  is_recommended = false,
  image_key = 'ff_cs_squad',
  map_name = 'Bermuda',
  entry_fee = 40.00,
  prize_pool = 1600.00,
  max_slots = 8,
  starts_at = '2027-01-16T14:30:00Z'::timestamptz,
  registration_deadline = '2027-01-16T13:30:00Z'::timestamptz,
  description = '[TEST DATA] Sample Garena Free Fire Classic Clash Squad (4v4) single-elimination bracket configuration for backend workflow verification. Kept in Draft until reviewed and published via the Admin Panel.',
  rules = jsonb_build_array(
    'Sample rule configuration for test verification only — not official Garena tournament rules.',
    '4v4 Classic Clash Squad single-elimination format across Quarterfinals, Semifinals, and Final.',
    'All squad members must match the Free Fire UID saved in their Hyper eSports profile.',
    'Emulators, hacks, exploits, and unsportsmanlike conduct result in disqualification.',
    'Room credentials remain hidden until published by organizers for registered participants.'
  ),
  prize_distribution = jsonb_build_array(
    jsonb_build_object('place', 'Champion (Sample)', 'reward', 1000),
    jsonb_build_object('place', 'Runner-Up (Sample)', 'reward', 450),
    jsonb_build_object('place', 'MVP (Sample)', 'reward', 150)
  ),
  updated_at = now()
WHERE slug = 'ff-classic-clash-squad-4v4';

-- Match Bracket Structure for Tournament 2 (Quarterfinals -> Semifinals -> Final)
INSERT INTO public.matches (
  tournament_id, round_number, match_number, stage_label, title, map_name, scheduled_at, status, is_room_published
)
SELECT t.id, v.round_number, v.match_number, v.stage_label, v.title, v.map_name, v.scheduled_at, 'scheduled', false
FROM public.tournaments t
CROSS JOIN (
  VALUES
    (1, 1, 'Quarterfinal', 'CS 4v4 — Quarterfinal 1', 'Bermuda', '2027-01-16T14:30:00Z'::timestamptz),
    (1, 2, 'Quarterfinal', 'CS 4v4 — Quarterfinal 2', 'Bermuda', '2027-01-16T14:30:00Z'::timestamptz),
    (1, 3, 'Quarterfinal', 'CS 4v4 — Quarterfinal 3', 'Bermuda', '2027-01-16T15:00:00Z'::timestamptz),
    (1, 4, 'Quarterfinal', 'CS 4v4 — Quarterfinal 4', 'Bermuda', '2027-01-16T15:00:00Z'::timestamptz),
    (2, 1, 'Semifinal', 'CS 4v4 — Semifinal 1', 'Bermuda', '2027-01-16T15:30:00Z'::timestamptz),
    (2, 2, 'Semifinal', 'CS 4v4 — Semifinal 2', 'Bermuda', '2027-01-16T15:30:00Z'::timestamptz),
    (3, 1, 'Final', 'CS 4v4 — Grand Final', 'Bermuda', '2027-01-16T16:15:00Z'::timestamptz)
) AS v(round_number, match_number, stage_label, title, map_name, scheduled_at)
WHERE t.slug = 'ff-classic-clash-squad-4v4'
ON CONFLICT (tournament_id, round_number, match_number) DO NOTHING;

-- ---------------------------------------------------------------------------
-- 3. Neutral Product FAQs (idempotent, no mock/phase labels)
-- ---------------------------------------------------------------------------
INSERT INTO public.faqs (slug, category, question, answer, sort_order, is_active)
VALUES
  (
    'room-credentials-timing',
    'Tournaments',
    'When are Room ID and Password released?',
    'Room credentials are published by tournament organizers before the scheduled match start time. Once released, they appear automatically under your registered match in the Matches tab.',
    1,
    true
  ),
  (
    'tournament-entry-registration',
    'Tournaments',
    'How do I register for a tournament?',
    'Complete your Free Fire IGN and UID in your profile, select an upcoming tournament with open slots, verify your wallet balance, and tap Register. Entry confirmation and slot assignment happen atomically on our server.',
    2,
    true
  ),
  (
    'wallet-deposit-winning-balance',
    'Wallet',
    'What is the difference between Deposit and Winning Balance?',
    'Deposit Balance is used to pay tournament entry fees. Winning Balance holds verified tournament prizes and is eligible for withdrawal requests.',
    3,
    true
  ),
  (
    'wallet-deposit-verification',
    'Wallet',
    'How do deposit and withdrawal requests work?',
    'Deposit and withdrawal requests are recorded as Pending until verified and processed by Hyper eSports billing operations. Balances are only credited or paid out after verification.',
    4,
    true
  ),
  (
    'team-management-limits',
    'Teams',
    'How many players can join a team?',
    'Each team can hold up to 5 members (1 leader and up to 4 members). Team leaders can invite players, review join requests, transfer leadership, or disband the team.',
    5,
    true
  ),
  (
    'game-uid-changes',
    'Account',
    'Can I update my Free Fire IGN or UID?',
    'Yes. Go to Profile → Edit Profile to keep your IGN and Free Fire UID accurate before registering for upcoming matches.',
    6,
    true
  )
ON CONFLICT (slug) DO NOTHING;
