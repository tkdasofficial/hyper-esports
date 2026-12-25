-- Hyper eSports Phase 1: Essential Authentication & User Profiles Schema
-- Stores only non-secret user profile fields linked to auth.users.
-- Never stores passwords, OTPs, access tokens, or secret credentials.

CREATE TABLE IF NOT EXISTS public.profiles (
  id uuid PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
  email text NOT NULL UNIQUE,
  auth_provider text NOT NULL DEFAULT 'email' CHECK (auth_provider IN ('email', 'google')),
  legal_name text NOT NULL DEFAULT '',
  username text,
  date_of_birth text,
  ign text,
  game_uid text,
  avatar_url text,
  is_verified boolean NOT NULL DEFAULT false,
  registration_step smallint NOT NULL DEFAULT 1 CHECK (registration_step BETWEEN 1 AND 3),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT profiles_username_format_chk CHECK (
    username IS NULL OR username = '' OR username ~ '^[A-Za-z0-9_]{3,16}$'
  ),
  CONSTRAINT profiles_game_uid_format_chk CHECK (
    game_uid IS NULL OR game_uid = '' OR game_uid ~ '^[0-9]{8,12}$'
  ),
  CONSTRAINT profiles_dob_format_chk CHECK (
    date_of_birth IS NULL OR date_of_birth = '' OR date_of_birth ~ '^[0-9]{2}/[0-9]{2}/[0-9]{4}$'
  )
);

-- Case-insensitive unique username index (ignores unset/empty usernames before onboarding)
CREATE UNIQUE INDEX IF NOT EXISTS idx_profiles_username_lower_unique
  ON public.profiles (lower(username))
  WHERE username IS NOT NULL AND username <> '';

-- Lookup index on email
CREATE INDEX IF NOT EXISTS idx_profiles_email_lower
  ON public.profiles (lower(email));

-- Enable Row Level Security (strict least-privilege access)
ALTER TABLE public.profiles ENABLE ROW LEVEL SECURITY;

-- Policies: Users may only read, insert (safe fallback), and update their own profile.
DROP POLICY IF EXISTS profiles_select_own ON public.profiles;
CREATE POLICY profiles_select_own
  ON public.profiles
  FOR SELECT
  TO authenticated
  USING (auth.uid() = id);

DROP POLICY IF EXISTS profiles_insert_own ON public.profiles;
CREATE POLICY profiles_insert_own
  ON public.profiles
  FOR INSERT
  TO authenticated
  WITH CHECK (
    auth.uid() = id
    AND is_verified = false
    AND email = lower(coalesce(auth.jwt() ->> 'email', email))
  );

DROP POLICY IF EXISTS profiles_update_own ON public.profiles;
CREATE POLICY profiles_update_own
  ON public.profiles
  FOR UPDATE
  TO authenticated
  USING (auth.uid() = id)
  WITH CHECK (auth.uid() = id);

-- Prevent clients from mutating immutable/privileged profile columns and keep updated_at fresh
CREATE OR REPLACE FUNCTION public.protect_profile_columns()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
  -- Always preserve immutable identity and privilege columns on client updates
  IF current_user IN ('authenticated', 'anon') THEN
    NEW.id := OLD.id;
    NEW.email := OLD.email;
    NEW.auth_provider := OLD.auth_provider;
    NEW.is_verified := OLD.is_verified;
    NEW.created_at := OLD.created_at;
  END IF;
  IF NEW.username IS NOT NULL THEN
    NEW.username := btrim(NEW.username);
    IF NEW.username = '' THEN
      NEW.username := NULL;
    END IF;
  END IF;
  IF NEW.legal_name IS NOT NULL THEN
    NEW.legal_name := btrim(NEW.legal_name);
  END IF;
  IF NEW.ign IS NOT NULL THEN
    NEW.ign := btrim(NEW.ign);
    IF NEW.ign = '' THEN
      NEW.ign := NULL;
    END IF;
  END IF;
  IF NEW.game_uid IS NOT NULL THEN
    NEW.game_uid := btrim(NEW.game_uid);
    IF NEW.game_uid = '' THEN
      NEW.game_uid := NULL;
    END IF;
  END IF;
  IF NEW.date_of_birth IS NOT NULL THEN
    NEW.date_of_birth := btrim(NEW.date_of_birth);
    IF NEW.date_of_birth = '' THEN
      NEW.date_of_birth := NULL;
    END IF;
  END IF;
  NEW.updated_at := now();
  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_protect_profile_columns ON public.profiles;
CREATE TRIGGER trg_protect_profile_columns
  BEFORE UPDATE ON public.profiles
  FOR EACH ROW
  EXECUTE FUNCTION public.protect_profile_columns();

-- Automatically create a profile row on first successful authentication (Email OTP or Google)
CREATE OR REPLACE FUNCTION public.handle_new_auth_user()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_provider text;
  v_name text;
  v_avatar text;
BEGIN
  v_provider := CASE
    WHEN lower(coalesce(NEW.raw_app_meta_data ->> 'provider', '')) = 'google' THEN 'google'
    ELSE 'email'
  END;

  v_name := btrim(coalesce(
    NEW.raw_user_meta_data ->> 'full_name',
    NEW.raw_user_meta_data ->> 'name',
    ''
  ));

  v_avatar := nullif(btrim(coalesce(
    NEW.raw_user_meta_data ->> 'avatar_url',
    NEW.raw_user_meta_data ->> 'picture',
    ''
  )), '');

  INSERT INTO public.profiles (
    id,
    email,
    auth_provider,
    legal_name,
    avatar_url,
    registration_step
  )
  VALUES (
    NEW.id,
    lower(NEW.email),
    v_provider,
    v_name,
    v_avatar,
    1
  )
  ON CONFLICT (id) DO NOTHING;

  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS on_auth_user_created ON auth.users;
CREATE TRIGGER on_auth_user_created
  AFTER INSERT ON auth.users
  FOR EACH ROW
  EXECUTE FUNCTION public.handle_new_auth_user();

-- Safely backfill avatar/legal_name if an existing Email user links Google later (no duplicates)
CREATE OR REPLACE FUNCTION public.handle_auth_user_updated()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_name text;
  v_avatar text;
BEGIN
  v_name := nullif(btrim(coalesce(
    NEW.raw_user_meta_data ->> 'full_name',
    NEW.raw_user_meta_data ->> 'name',
    ''
  )), '');

  v_avatar := nullif(btrim(coalesce(
    NEW.raw_user_meta_data ->> 'avatar_url',
    NEW.raw_user_meta_data ->> 'picture',
    ''
  )), '');

  UPDATE public.profiles
  SET
    email = lower(coalesce(NEW.email, email)),
    legal_name = CASE WHEN (legal_name IS NULL OR legal_name = '') AND v_name IS NOT NULL THEN v_name ELSE legal_name END,
    avatar_url = CASE WHEN (avatar_url IS NULL OR avatar_url = '') AND v_avatar IS NOT NULL THEN v_avatar ELSE avatar_url END,
    updated_at = now()
  WHERE id = NEW.id;

  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS on_auth_user_updated ON auth.users;
CREATE TRIGGER on_auth_user_updated
  AFTER UPDATE OF email, raw_user_meta_data, raw_app_meta_data ON auth.users
  FOR EACH ROW
  EXECUTE FUNCTION public.handle_auth_user_updated();

-- Safe RPC to check username availability without exposing other users' profiles
CREATE OR REPLACE FUNCTION public.is_username_available(p_username text)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
  SELECT
    p_username IS NOT NULL
    AND btrim(p_username) ~ '^[A-Za-z0-9_]{3,16}$'
    AND NOT EXISTS (
      SELECT 1
      FROM public.profiles
      WHERE lower(username) = lower(btrim(p_username))
        AND id IS DISTINCT FROM auth.uid()
    );
$$;

REVOKE ALL ON FUNCTION public.is_username_available(text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_username_available(text) TO authenticated;

-- Restrict table privileges explicitly
REVOKE ALL ON TABLE public.profiles FROM PUBLIC, anon;
GRANT SELECT, INSERT, UPDATE ON TABLE public.profiles TO authenticated;
GRANT ALL ON TABLE public.profiles TO service_role;
