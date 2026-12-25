-- Hyper eSports: Publish the two existing Free Fire test tournaments for Test View.
-- Updates existing records IN PLACE (no duplicates). Keeps is_test_data = true.

UPDATE public.tournaments
SET
  status = 'upcoming',
  is_featured = true,
  is_recommended = true,
  entry_fee = 0.00,
  prize_pool = 2500.00,
  max_slots = 12,
  starts_at = '2027-01-15T14:30:00Z'::timestamptz,
  registration_deadline = '2027-01-15T13:30:00Z'::timestamptz,
  description = '[TEST VIEW] Free Fire Battle Royale Squad test tournament published for in-app viewing and registration testing. Sample configuration only — no real money payments.',
  updated_at = now()
WHERE slug = 'ff-battle-royale-squad';

UPDATE public.tournaments
SET
  status = 'upcoming',
  is_featured = true,
  is_recommended = true,
  entry_fee = 0.00,
  prize_pool = 1600.00,
  max_slots = 8,
  starts_at = '2027-01-16T14:30:00Z'::timestamptz,
  registration_deadline = '2027-01-16T13:30:00Z'::timestamptz,
  description = '[TEST VIEW] Free Fire Classic Clash Squad (4v4) test tournament published for in-app viewing and registration testing. Sample configuration only — no real money payments.',
  updated_at = now()
WHERE slug = 'ff-classic-clash-squad-4v4';

-- Log audit entries for traceability
INSERT INTO public.console_audit_logs (category, action, target_type, target_id, details)
SELECT
  'tournament',
  'test_tournament_published',
  'tournaments',
  t.id::text,
  jsonb_build_object(
    'title', t.title,
    'slug', t.slug,
    'status', t.status,
    'is_test_data', t.is_test_data,
    'entry_fee', t.entry_fee
  )
FROM public.tournaments t
WHERE t.slug IN ('ff-battle-royale-squad', 'ff-classic-clash-squad-4v4');
