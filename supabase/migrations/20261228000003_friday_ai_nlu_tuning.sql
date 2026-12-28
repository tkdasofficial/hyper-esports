-- =============================================================================
-- Migration: 20261228000003_friday_ai_nlu_tuning.sql
-- Purpose: Prevent single-word Hinglish money terms from over-boosting wallet
--          balance articles over payment recovery articles, and chunk articles
--          by both ## and ### headings for finer-grained retrieval.
-- =============================================================================

CREATE OR REPLACE FUNCTION public.internal_normalize_friday_query(p_text text)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v text := lower(btrim(coalesce(p_text, '')));
BEGIN
    -- Transliterate common Devanagari support words into canonical search concepts
    v := replace(v, 'पेमेंट', 'payment');
    v := replace(v, 'ऑर्डर', 'order');
    v := replace(v, 'एक्सपायर', 'expired');
    v := replace(v, 'कट गया', 'deducted expired');
    v := replace(v, 'पैसा', 'money');
    v := replace(v, 'पैसे', 'money');
    v := replace(v, 'वॉलेट', 'wallet');
    v := replace(v, 'बैलेंस', 'balance');
    v := replace(v, 'रिफंड', 'refund');
    v := replace(v, 'विड्रॉ', 'withdraw');
    v := replace(v, 'निकालना', 'withdraw');
    v := replace(v, 'टूर्नामेंट', 'tournament');
    v := replace(v, 'मैच', 'match');
    v := replace(v, 'ओटीपी', 'otp login');
    v := replace(v, 'मदद', 'help support');
    v := replace(v, 'शिकायत', 'complaint dispute');
    v := replace(v, 'रसीद', 'receipt evidence');
    v := replace(v, 'हैकर', 'hacker cheat');
    v := replace(v, 'क्रैश', 'crash bug');

    -- Multi-word Hinglish recovery phrases FIRST so intent stays precise
    v := regexp_replace(v, '\m(kat gaya|paise kate|paisa kat|cut ho gaya|deduct ho gaya|deducted|debited)\M', 'money deducted expired not credited', 'g');
    v := regexp_replace(v, '\m(nahi aaya|nhi aaya|nahin aaya|nahi mila|nhi mila|not received|missing)\M', 'not credited missing credit', 'g');

    -- Single-word Hinglish & typo expansion (keep "paisa" scoped to "money" so it does not falsely match "deposit balance")
    v := regexp_replace(v, '\m(withdrw|widraw|widhdraw|withdarw|nikalna|nikal|cashout)\M', 'withdraw payout', 'g');
    v := regexp_replace(v, '\m(wining|winnings|jeeta|inaam)\M', 'winnings prize', 'g');
    v := regexp_replace(v, '\m(balnce|balanc|blnce|blnc)\M', 'balance', 'g');
    v := regexp_replace(v, '\m(tournamnt|turnament|tourny|turney|khelna)\M', 'tournament match join', 'g');
    v := regexp_replace(v, '\m(expir|expire|expired|khatam|timeout)\M', 'expired timeout', 'g');
    v := regexp_replace(v, '\m(rejet|rejeted|rejected|declind|declined)\M', 'rejected declined', 'g');
    v := regexp_replace(v, '\m(paisa|paise|rupay|rupee|rupees|rs)\M', 'money', 'g');
    v := regexp_replace(v, '\m(shikayat|complaint|baat|agent|human|staff)\M', 'support ticket human', 'g');
    v := regexp_replace(v, '\m(hang|freeze|crashing|crashed|glitch|stuck|lag)\M', 'bug crash error', 'g');
    v := regexp_replace(v, '\m(scam|cheat|cheater|hack|hacker|emulater|emulator)\M', 'hacker cheat dispute', 'g');
    v := regexp_replace(v, '\m(utr|rrn|ref|reference|receipt|screensht|screenshot|ss|proof)\M', 'receipt evidence proof', 'g');
    v := regexp_replace(v, '\m(add|dalna|recharge|topup)\M', 'deposit add funds', 'g');
    v := regexp_replace(v, '\m(otp|signin|login|logout)\M', 'login otp account', 'g');

    RETURN v;
END;
$$;

REVOKE ALL ON FUNCTION public.internal_normalize_friday_query(text) FROM PUBLIC, anon, authenticated;

-- Fine-grained chunking across ## and ### sections
CREATE OR REPLACE FUNCTION public.internal_rebuild_article_chunks(p_article_id uuid)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_art public.ai_knowledge_articles;
    v_parts text[];
    v_part text;
    v_idx integer := 0;
    v_first_line text;
    v_heading text;
BEGIN
    SELECT * INTO v_art FROM public.ai_knowledge_articles WHERE id = p_article_id;
    IF v_art.id IS NULL THEN RETURN; END IF;

    DELETE FROM public.ai_knowledge_chunks WHERE article_id = p_article_id;

    v_parts := regexp_split_to_array(v_art.body_markdown, E'\n(?=#{2,3} )');
    FOREACH v_part IN ARRAY v_parts LOOP
        v_part := btrim(v_part);
        IF v_part = '' THEN CONTINUE; END IF;
        v_first_line := split_part(v_part, E'\n', 1);
        v_heading := CASE
            WHEN v_first_line LIKE '### %' THEN btrim(substr(v_first_line, 5))
            WHEN v_first_line LIKE '## %' THEN btrim(substr(v_first_line, 4))
            ELSE v_art.title
        END;
        INSERT INTO public.ai_knowledge_chunks (article_id, chunk_index, heading, content_markdown, search_tsv)
        VALUES (
            p_article_id,
            v_idx,
            v_heading,
            v_part,
            setweight(to_tsvector('english', coalesce(v_heading, '') || ' ' || coalesce(array_to_string(v_art.search_terms, ' '), '')), 'A') ||
            setweight(to_tsvector('english', coalesce(array_to_string(v_art.hinglish_terms, ' '), '')), 'B') ||
            setweight(to_tsvector('english', v_part), 'C')
        );
        v_idx := v_idx + 1;
    END LOOP;
END;
$$;

REVOKE ALL ON FUNCTION public.internal_rebuild_article_chunks(uuid) FROM PUBLIC, anon, authenticated;

-- Rebuild all existing article chunks with finer section boundaries
DO $$
DECLARE
    v_row record;
BEGIN
    FOR v_row IN SELECT id FROM public.ai_knowledge_articles LOOP
        PERFORM public.internal_rebuild_article_chunks(v_row.id);
    END LOOP;
END $$;
