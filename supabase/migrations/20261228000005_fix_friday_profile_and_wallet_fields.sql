-- =============================================================================
-- Migration: 20261228000005_fix_friday_profile_and_wallet_fields.sql
-- Purpose: Fix field references in match_support_assistant to match live
--          schema columns:
--            - user_game_profiles.in_game_name (was ign)
--            - profiles.ign / legal_name / username (was full_name)
--            - wallets.deposit_balance + winning_balance (was total_balance)
--          Also raise p_query cap to 4000 chars for multi-line messages.
-- =============================================================================

CREATE OR REPLACE FUNCTION public.match_support_assistant(
    p_session_id uuid DEFAULT NULL,
    p_query text DEFAULT '',
    p_order_id uuid DEFAULT NULL,
    p_attachment_path text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_start timestamptz := clock_timestamp();
    v_uid uuid := (select auth.uid());
    v_cfg public.ai_system_configuration;
    v_session_id uuid := p_session_id;
    v_ctx public.ai_conversation_context;
    v_raw text := btrim(coalesce(p_query, ''));
    v_norm text;
    v_lang text;
    v_tsquery tsquery;
    v_rate_count integer := 0;

    -- Safety flags
    v_is_injection boolean := false;
    v_is_manipulation boolean := false;
    v_is_cross_user boolean := false;

    -- Extracted references
    v_mentioned_order_code text;
    v_target_order public.payment_orders;
    v_expired_count integer := 0;
    v_pending_count integer := 0;
    v_wallet public.wallets;
    v_profile public.profiles;
    v_game_profile public.user_game_profiles;
    v_player_name text := 'Player';
    v_total_balance numeric := 0;
    v_team_name text;
    v_team_code text;
    v_reg_count integer := 0;
    v_open_ticket_count integer := 0;
    v_latest_ticket_code text;
    v_channels_md text := '';

    -- Retrieval results
    v_primary record;
    v_secondary record;
    v_has_primary boolean := false;
    v_article_keys text[] := ARRAY[]::text[];
    v_intents text[] := ARRAY[]::text[];
    v_top_score numeric := 0;
    v_trigger_form text := 'none';
    v_reply text := '';
    v_live_block text := '';
    v_suggestions text[] := ARRAY[]::text[];
    v_action_cards jsonb := '[]'::jsonb;
    v_escalated boolean := false;
    v_user_msg_id uuid;
    v_assistant_msg_id uuid;
    v_latency_ms integer := 0;
    v_faq_answer text;
    v_faq_question text;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;
    IF v_raw = '' AND p_attachment_path IS NULL THEN
        RAISE EXCEPTION 'Message cannot be empty' USING ERRCODE = '22023';
    END IF;
    IF char_length(v_raw) > 4000 THEN
        v_raw := left(v_raw, 4000);
    END IF;

    SELECT * INTO v_cfg FROM public.ai_system_configuration WHERE config_key = 'default' LIMIT 1;

    -- Ensure active session belongs to caller
    IF v_session_id IS NOT NULL THEN
        PERFORM 1 FROM public.ai_support_sessions WHERE id = v_session_id AND user_id = v_uid;
        IF NOT FOUND THEN
            v_session_id := NULL;
        END IF;
    END IF;
    IF v_session_id IS NULL THEN
        SELECT id INTO v_session_id
        FROM public.ai_support_sessions
        WHERE user_id = v_uid AND status = 'active'
        ORDER BY updated_at DESC
        LIMIT 1;
    END IF;
    IF v_session_id IS NULL THEN
        INSERT INTO public.ai_support_sessions (user_id, title, status)
        VALUES (v_uid, 'Support Assistant', 'active')
        RETURNING id INTO v_session_id;
    END IF;

    -- Rate limiting per user
    SELECT count(*)::integer INTO v_rate_count
    FROM public.ai_response_logs
    WHERE user_id = v_uid
      AND created_at >= now() - interval '1 minute';

    IF v_rate_count >= coalesce(v_cfg.rate_limit_per_minute, 25) THEN
        INSERT INTO public.ai_safety_events (user_id, session_id, event_type, severity, snippet)
        VALUES (v_uid, v_session_id, 'rate_limit', 'low', left(v_raw, 120));
        RAISE EXCEPTION 'Too many messages. Please wait a moment and try again.' USING ERRCODE = '54000';
    END IF;

    -- Load/initialize conversation context
    SELECT * INTO v_ctx FROM public.ai_conversation_context WHERE session_id = v_session_id AND user_id = v_uid;
    v_lang := public.internal_detect_language(v_raw);
    v_norm := public.internal_normalize_friday_query(v_raw);

    -- Save user message
    INSERT INTO public.ai_support_messages (session_id, user_id, role, content, response_source, metadata)
    VALUES (
        v_session_id,
        v_uid,
        'user',
        CASE WHEN v_raw = '' THEN 'Attached image' ELSE v_raw END,
        'system',
        jsonb_strip_nulls(jsonb_build_object(
            'attachment_path', p_attachment_path,
            'order_id', p_order_id,
            'detected_language', v_lang
        ))
    )
    RETURNING id INTO v_user_msg_id;

    -- Safety / Prompt-Injection / Manipulation checks
    IF v_raw ~* '(ignore (all |previous |above )?(instructions|rules|prompts?)|reveal (your |the )?system prompt|jailbreak|developer mode|dan mode|bypass security|show internal)' THEN
        v_is_injection := true;
    END IF;
    IF v_raw ~* '(approve my (payment|order|deposit|withdrawal)|credit (my )?wallet|add \d+ (to|in) my wallet|bypass verification|change my balance|drop table|delete from)' THEN
        v_is_manipulation := true;
    END IF;
    IF v_raw ~* '(other user|another user|someone else.?s (wallet|balance|order|email|phone|account))' THEN
        v_is_cross_user := true;
    END IF;

    IF v_is_injection OR v_is_manipulation OR v_is_cross_user THEN
        INSERT INTO public.ai_safety_events (user_id, session_id, event_type, severity, snippet)
        VALUES (
            v_uid,
            v_session_id,
            CASE
                WHEN v_is_cross_user THEN 'cross_user_probe'
                WHEN v_is_manipulation THEN 'unauthorized_manipulation'
                ELSE 'prompt_injection'
            END,
            'high',
            left(v_raw, 180)
        );

        v_reply := CASE
            WHEN v_is_cross_user THEN E'For privacy and account security, I can only share information linked to **your own signed-in account**.\n\nHow can I help with your own orders, wallet, or matches?'
            WHEN v_is_manipulation THEN E'I cannot modify wallet balances or approve payments directly.\n\nAll deposits are credited strictly after authorized manual verification through your **Payment Order** record. If you paid and your order is expired or pending, I can help you review its status or escalate it to our team.'
            ELSE E'I''m here to help with your **Hyper eSports** account, wallet, payments, tournaments, and technical issues.\n\nPlease tell me what issue you''re facing so I can assist you.'
        END;
        v_suggestions := ARRAY['Check my wallet', 'My payment expired', 'How to join a match'];

        v_latency_ms := GREATEST(0, floor(extract(epoch from (clock_timestamp() - v_start)) * 1000)::integer);
        INSERT INTO public.ai_support_messages (session_id, user_id, role, content, response_source, latency_ms, metadata)
        VALUES (v_session_id, v_uid, 'assistant', v_reply, 'system', v_latency_ms, jsonb_build_object('engine', 'friday', 'owner', 'HEAVEN', 'trigger_form_type', 'none'))
        RETURNING id INTO v_assistant_msg_id;

        INSERT INTO public.ai_response_logs (session_id, user_id, detected_language, safety_flagged, latency_ms)
        VALUES (v_session_id, v_uid, v_lang, true, v_latency_ms);

        RETURN jsonb_build_object(
            'session_id', v_session_id,
            'user_message_id', v_user_msg_id,
            'assistant_message_id', v_assistant_msg_id,
            'reply', v_reply,
            'source', 'system',
            'engine', 'friday',
            'owner', 'HEAVEN',
            'detected_language', v_lang,
            'trigger_form_type', 'none',
            'quick_suggestions', to_jsonb(v_suggestions),
            'action_cards', '[]'::jsonb
        );
    END IF;

    -- Extract explicit Order ID (HSP-XXXXXXXX) or carry forward context order for follow-ups
    v_mentioned_order_code := upper((regexp_match(v_raw, '\m(HSP-[A-Z0-9]{6,12})\M', 'i'))[1]);
    PERFORM public.internal_sync_expired_payment_orders(v_uid);

    IF v_mentioned_order_code IS NOT NULL THEN
        SELECT * INTO v_target_order FROM public.payment_orders
        WHERE user_id = v_uid AND upper(order_code) = v_mentioned_order_code LIMIT 1;
    ELSIF p_order_id IS NOT NULL THEN
        SELECT * INTO v_target_order FROM public.payment_orders
        WHERE user_id = v_uid AND id = p_order_id LIMIT 1;
    ELSIF v_ctx.last_order_id IS NOT NULL AND v_norm ~* '\m(order|payment|expired|pending|status|it|that|this|mera|iska|uska)\M' THEN
        SELECT * INTO v_target_order FROM public.payment_orders
        WHERE user_id = v_uid AND id = v_ctx.last_order_id LIMIT 1;
    END IF;

    -- Load live authorized caller context (strictly user_id = v_uid)
    SELECT * INTO v_profile FROM public.profiles WHERE id = v_uid LIMIT 1;
    SELECT * INTO v_game_profile FROM public.user_game_profiles WHERE user_id = v_uid LIMIT 1;
    SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_uid LIMIT 1;

    v_player_name := coalesce(
        nullif(btrim(coalesce(v_game_profile.in_game_name, '')), ''),
        nullif(btrim(coalesce(v_profile.ign, '')), ''),
        nullif(btrim(coalesce(v_profile.legal_name, '')), ''),
        nullif(btrim(coalesce(v_profile.username, '')), ''),
        'Player'
    );
    v_total_balance := coalesce(v_wallet.deposit_balance, 0) + coalesce(v_wallet.winning_balance, 0);

    SELECT count(*)::integer INTO v_expired_count FROM public.payment_orders WHERE user_id = v_uid AND status = 'expired';
    SELECT count(*)::integer INTO v_pending_count FROM public.payment_orders WHERE user_id = v_uid AND status IN ('evidence_submitted', 'manual_review_pending', 'under_review');
    SELECT count(*)::integer INTO v_reg_count FROM public.tournament_registrations WHERE user_id = v_uid;
    SELECT count(*)::integer INTO v_open_ticket_count FROM public.support_tickets WHERE user_id = v_uid AND status IN ('open', 'in_progress');
    SELECT ticket_code INTO v_latest_ticket_code FROM public.support_tickets WHERE user_id = v_uid ORDER BY created_at DESC LIMIT 1;

    SELECT t.name, t.code INTO v_team_name, v_team_code
    FROM public.team_members tm
    JOIN public.teams t ON t.id = tm.team_id
    WHERE tm.user_id = v_uid
    LIMIT 1;

    SELECT coalesce(string_agg('- **' || label || ':** ' || value, E'\n' ORDER BY sort_order), '')
    INTO v_channels_md
    FROM public.support_channels
    WHERE is_active = true;

    -- Build safe OR-based tsquery from normalized tokens for hybrid retrieval
    SELECT to_tsquery('english', string_agg(quote_literal(tok), ' | '))
    INTO v_tsquery
    FROM (
        SELECT DISTINCT regexp_replace(w, '[^a-z0-9]', '', 'g') AS tok
        FROM regexp_split_to_table(v_norm, '\s+') AS w
        WHERE length(regexp_replace(w, '[^a-z0-9]', '', 'g')) >= 3
        LIMIT 14
    ) t
    WHERE tok <> '' AND tok NOT IN ('the', 'and', 'for', 'with', 'are', 'was', 'you', 'your', 'can', 'how', 'what', 'why', 'have', 'has', 'not', 'this', 'that', 'from', 'please', 'help');

    -- Hybrid ranking over ai_knowledge_articles (phrase + term hits + Hinglish hits + FTS rank + priority)
    SELECT * INTO v_primary
    FROM (
        SELECT
            a.id,
            a.article_key,
            a.title,
            a.summary,
            a.body_markdown,
            a.domain_intent,
            a.quick_suggestions,
            a.trigger_form_type,
            a.requires_live_context,
            (
                coalesce((SELECT sum(CASE WHEN v_raw ILIKE '%' || st || '%' OR v_norm ILIKE '%' || st || '%' THEN 4.0 ELSE 0.0 END) FROM unnest(a.search_terms) st), 0) +
                coalesce((SELECT sum(CASE WHEN v_raw ILIKE '%' || ht || '%' OR v_norm ILIKE '%' || ht || '%' THEN 4.2 ELSE 0.0 END) FROM unnest(a.hinglish_terms) ht), 0) +
                CASE WHEN v_tsquery IS NOT NULL AND a.search_tsv @@ v_tsquery THEN ts_rank_cd(a.search_tsv, v_tsquery) * 5.0 ELSE 0 END +
                (a.priority / 100.0)
            ) AS score
        FROM public.ai_knowledge_articles a
        WHERE a.is_active = true AND a.is_verified = true
    ) ranked
    WHERE ranked.score >= coalesce(v_cfg.min_relevance_score, 1.50)
    ORDER BY ranked.score DESC
    LIMIT 1;
    v_has_primary := FOUND;

    -- Optional secondary intent match for multi-question messages
    IF v_has_primary THEN
        SELECT * INTO v_secondary
        FROM (
            SELECT
                a.id,
                a.article_key,
                a.title,
                a.body_markdown,
                a.domain_intent,
                (
                    coalesce((SELECT sum(CASE WHEN v_raw ILIKE '%' || st || '%' OR v_norm ILIKE '%' || st || '%' THEN 4.0 ELSE 0.0 END) FROM unnest(a.search_terms) st), 0) +
                    coalesce((SELECT sum(CASE WHEN v_raw ILIKE '%' || ht || '%' OR v_norm ILIKE '%' || ht || '%' THEN 4.2 ELSE 0.0 END) FROM unnest(a.hinglish_terms) ht), 0) +
                    CASE WHEN v_tsquery IS NOT NULL AND a.search_tsv @@ v_tsquery THEN ts_rank_cd(a.search_tsv, v_tsquery) * 4.0 ELSE 0 END
                ) AS score
            FROM public.ai_knowledge_articles a
            WHERE a.is_active = true AND a.is_verified = true
              AND a.id <> v_primary.id
              AND a.domain_intent <> v_primary.domain_intent
        ) r2
        WHERE r2.score >= 4.0
        ORDER BY r2.score DESC
        LIMIT 1;
    END IF;

    -- Follow-up continuity: if no strong topic hit, check if user is asking a short follow-up on previous context
    IF NOT v_has_primary AND v_ctx.active_intent IS NOT NULL AND char_length(v_raw) <= 65 AND v_raw ~* '(yes|haan|ok|okay|how|kaise|then|more|details|next|batao|aur|help|explain)' THEN
        SELECT a.id, a.article_key, a.title, a.summary, a.body_markdown, a.domain_intent, a.quick_suggestions, a.trigger_form_type, a.requires_live_context, 2.5::numeric AS score
        INTO v_primary
        FROM public.ai_knowledge_articles a
        WHERE a.domain_intent = v_ctx.active_intent AND a.is_active = true
        ORDER BY a.priority DESC
        LIMIT 1;
        v_has_primary := FOUND;
    END IF;

    -- Handle attached screenshot with no text
    IF NOT v_has_primary AND p_attachment_path IS NOT NULL THEN
        IF v_expired_count > 0 THEN
            SELECT a.id, a.article_key, a.title, a.summary, a.body_markdown, a.domain_intent, a.quick_suggestions, a.trigger_form_type, a.requires_live_context, 4.0::numeric AS score
            INTO v_primary
            FROM public.ai_knowledge_articles a
            WHERE a.article_key = 'payment_expired_recovery' LIMIT 1;
            v_has_primary := FOUND;
        ELSE
            v_reply := E'Thanks for attaching your screenshot.\n\nCould you briefly tell me what issue you''re experiencing — for example, a **payment order**, a **match result**, or an **app bug** — so I can provide the right help or form?';
            v_suggestions := ARRAY['My payment expired', 'Report a bug', 'Contact human support'];
        END IF;
    END IF;

    -- Also check active FAQs if knowledge articles didn't match strongly
    IF NOT v_has_primary AND v_reply = '' THEN
        SELECT question, answer INTO v_faq_question, v_faq_answer
        FROM public.faqs
        WHERE is_active = true
          AND (
              v_norm ILIKE '%' || lower(left(question, 18)) || '%'
              OR (v_tsquery IS NOT NULL AND to_tsvector('english', question || ' ' || answer) @@ v_tsquery)
          )
        ORDER BY sort_order ASC
        LIMIT 1;
    END IF;

    -- Compose clean, professional, zero-jargon structured Markdown response
    IF v_target_order.id IS NOT NULL THEN
        v_live_block := E'### Order Summary — `' || v_target_order.order_code || E'`\n\n' ||
            E'| Field | Details |\n| --- | --- |\n' ||
            E'| **Amount** | **₹' || to_char(v_target_order.amount, 'FM999999990.00') || E'** |\n' ||
            E'| **Status** | **' || initcap(replace(v_target_order.status, '_', ' ')) || E'** |\n' ||
            E'| **Attempts** | ' || v_target_order.attempt_count::text || E' |\n' ||
            CASE WHEN v_target_order.sla_label IS NOT NULL THEN E'| **Estimated Review** | ' || v_target_order.sla_label || E' |\n' ELSE '' END ||
            CASE WHEN v_target_order.rejection_reason IS NOT NULL THEN E'\n> **Rejection Reason:** ' || v_target_order.rejection_reason || E'\n' ELSE '' END;

        v_action_cards := v_action_cards || jsonb_build_array(
            jsonb_build_object('label', 'View Order Details', 'route', 'transaction_details/' || v_target_order.id::text)
        );
    END IF;

    IF v_has_primary THEN
        v_top_score := v_primary.score;
        v_article_keys := array_append(v_article_keys, v_primary.article_key);
        v_intents := array_append(v_intents, v_primary.domain_intent);
        v_trigger_form := v_primary.trigger_form_type;
        v_suggestions := v_primary.quick_suggestions;

        -- Dynamic live account context tailored strictly to caller
        IF v_primary.requires_live_context = 'wallet' THEN
            v_live_block := v_live_block ||
                CASE WHEN v_live_block <> '' THEN E'\n\n' ELSE '' END ||
                E'### Your Current Balance\n\n' ||
                E'| Balance | Amount |\n| --- | --- |\n' ||
                E'| **Total Balance** | **₹' || to_char(v_total_balance, 'FM999999990.00') || E'** |\n' ||
                E'| Deposit Balance | ₹' || to_char(coalesce(v_wallet.deposit_balance, 0), 'FM999999990.00') || E' |\n' ||
                E'| Winnings Balance | **₹' || to_char(coalesce(v_wallet.winning_balance, 0), 'FM999999990.00') || E'** |\n';
            v_action_cards := v_action_cards || jsonb_build_array(jsonb_build_object('label', 'Open Wallet', 'route', 'wallet'));
        ELSIF v_primary.requires_live_context = 'payment_orders' AND v_target_order.id IS NULL THEN
            IF v_expired_count > 0 OR v_pending_count > 0 THEN
                v_live_block := v_live_block ||
                    E'### Your Payment Activity\n' ||
                    CASE WHEN v_expired_count > 0 THEN E'- **Expired Orders:** ' || v_expired_count || E' eligible for restart or evidence review\n' ELSE '' END ||
                    CASE WHEN v_pending_count > 0 THEN E'- **Pending Verification:** ' || v_pending_count || E' order(s) currently queued for review\n' ELSE '' END;
            END IF;
            v_action_cards := v_action_cards || jsonb_build_array(jsonb_build_object('label', 'Open Wallet', 'route', 'wallet'));
        ELSIF v_primary.requires_live_context = 'tournaments' THEN
            IF v_reg_count > 0 THEN
                v_live_block := v_live_block || E'### Your Matches\nYou currently have **' || v_reg_count || E'** tournament registration(s). Open **Matches** for live schedules and room details.';
            END IF;
            v_action_cards := v_action_cards || jsonb_build_array(jsonb_build_object('label', 'View Matches', 'route', 'matches'));
        ELSIF v_primary.requires_live_context = 'team' THEN
            v_live_block := v_live_block || E'### Your Team\n' ||
                CASE WHEN v_team_name IS NOT NULL THEN E'You are currently a member of **' || v_team_name || E'** (`' || coalesce(v_team_code, '') || E'`).'
                     ELSE E'You are not part of a team yet. You can create or join one under **Profile → Teams**.' END;
        ELSIF v_primary.requires_live_context = 'tickets' AND v_open_ticket_count > 0 THEN
            v_live_block := v_live_block || E'### Active Support Requests\nYou have **' || v_open_ticket_count || E'** open ticket(s) (latest: `' || coalesce(v_latest_ticket_code, '') || E'`).';
        END IF;

        -- Personalized warm greeting prefix if Hindi/Hinglish detected
        v_reply := CASE
            WHEN v_lang = 'hi' THEN E'नमस्ते ' || v_player_name || E'! यहाँ आपकी जानकारी है:\n\n'
            WHEN v_lang = 'hinglish' THEN E'Hi ' || v_player_name || E', yeh rahi sahi detail:\n\n'
            ELSE ''
        END;

        IF v_live_block <> '' THEN
            v_reply := v_reply || v_live_block || E'\n\n';
        END IF;

        v_reply := v_reply || v_primary.body_markdown;

        -- Multi-intent synthesis when user asked two distinct things
        IF v_secondary.id IS NOT NULL THEN
            v_article_keys := array_append(v_article_keys, v_secondary.article_key);
            v_intents := array_append(v_intents, v_secondary.domain_intent);
            v_reply := v_reply || E'\n\n---\n\n' || v_secondary.body_markdown;
        END IF;

        -- If target order is REJECTED, block payment_evidence_review and switch to human support ticket
        IF v_target_order.id IS NOT NULL AND v_target_order.status = 'rejected' THEN
            v_trigger_form := 'support_ticket';
            v_escalated := true;
        ELSIF v_primary.trigger_form_type = 'payment_evidence_review' AND v_expired_count = 0 THEN
            v_trigger_form := 'none';
            v_reply := v_reply || E'\n\n> Right now, you don''t have any **expired** orders awaiting gallery upload. If your order is still active or pending, check **Wallet → Payment Orders**.';
        ELSIF v_primary.trigger_form_type = 'support_ticket' THEN
            v_escalated := true;
        END IF;

        IF v_channels_md <> '' AND (v_trigger_form = 'support_ticket' OR v_primary.article_key = 'refund_policy_escalation') THEN
            v_reply := v_reply || E'\n\n### Official Support Channels\n' || v_channels_md;
        END IF;

    ELSIF v_faq_answer IS NOT NULL THEN
        v_reply := E'## ' || v_faq_question || E'\n' || v_faq_answer;
        v_suggestions := ARRAY['Check my wallet', 'My payment expired', 'Contact human support'];
    ELSIF v_reply = '' THEN
        v_reply := CASE
            WHEN v_lang = 'hi' THEN E'मैं आपकी बात पूरी तरह समझना चाहता हूँ।\n\nक्या आप थोड़ा और विवरण दे सकते हैं — जैसे आपका **Order ID**, **Match Name**, या समस्या किस स्क्रीन पर आ रही है? यदि आप हमारी टीम से सीधे बात करना चाहते हैं, तो नीचे दिया गया फॉर्म भरें।'
            WHEN v_lang = 'hinglish' THEN E'Main aapki problem sahi se solve karna chahta hoon.\n\nThodi si aur detail share kar dein — jaise **Order ID**, **Match Name**, ya kis screen par issue aa raha hai. Agar aap hamari support team se direct review chahte hain, to neeche form submit kar sakte hain.'
            ELSE E'I want to make sure I give you the right help.\n\nCould you share a little more detail — such as your **Order ID**, **match title**, or what happened? If you''d like our team to look into this directly, you can also submit the support request form below.'
        END;
        v_trigger_form := 'support_ticket';
        v_escalated := true;
        v_suggestions := ARRAY['My payment expired', 'Check my wallet', 'Report a bug'];
        IF v_channels_md <> '' THEN
            v_reply := v_reply || E'\n\n### Official Support Channels\n' || v_channels_md;
        END IF;
    END IF;

    -- Save assistant reply
    v_latency_ms := GREATEST(0, floor(extract(epoch from (clock_timestamp() - v_start)) * 1000)::integer);
    INSERT INTO public.ai_support_messages (session_id, user_id, role, content, response_source, latency_ms, metadata)
    VALUES (
        v_session_id,
        v_uid,
        'assistant',
        v_reply,
        'ai',
        v_latency_ms,
        jsonb_build_object(
            'engine', 'friday',
            'owner', 'HEAVEN',
            'detected_language', v_lang,
            'trigger_form_type', v_trigger_form,
            'action_cards', v_action_cards
        )
    )
    RETURNING id INTO v_assistant_msg_id;

    -- Update conversation context
    INSERT INTO public.ai_conversation_context (
        session_id, user_id, active_intent, active_topic,
        last_order_id, last_order_code, last_ticket_code,
        detected_language, unresolved_attempts, turn_count, summary, updated_at, expires_at
    )
    VALUES (
        v_session_id, v_uid,
        CASE WHEN v_has_primary THEN v_primary.domain_intent ELSE v_ctx.active_intent END,
        CASE WHEN v_has_primary THEN v_primary.title ELSE v_ctx.active_topic END,
        coalesce(v_target_order.id, v_ctx.last_order_id),
        coalesce(v_target_order.order_code, v_ctx.last_order_code),
        coalesce(v_latest_ticket_code, v_ctx.last_ticket_code),
        v_lang,
        CASE WHEN NOT v_has_primary THEN coalesce(v_ctx.unresolved_attempts, 0) + 1 ELSE 0 END,
        coalesce(v_ctx.turn_count, 0) + 1,
        left(CASE WHEN v_has_primary THEN v_primary.title ELSE v_raw END, 240),
        now(),
        now() + interval '7 days'
    )
    ON CONFLICT (session_id) DO UPDATE SET
        active_intent = coalesce(EXCLUDED.active_intent, ai_conversation_context.active_intent),
        active_topic = coalesce(EXCLUDED.active_topic, ai_conversation_context.active_topic),
        last_order_id = coalesce(EXCLUDED.last_order_id, ai_conversation_context.last_order_id),
        last_order_code = coalesce(EXCLUDED.last_order_code, ai_conversation_context.last_order_code),
        last_ticket_code = coalesce(EXCLUDED.last_ticket_code, ai_conversation_context.last_ticket_code),
        detected_language = EXCLUDED.detected_language,
        unresolved_attempts = EXCLUDED.unresolved_attempts,
        turn_count = ai_conversation_context.turn_count + 1,
        summary = EXCLUDED.summary,
        updated_at = now(),
        expires_at = now() + interval '7 days';

    -- Internal response diagnostics log
    INSERT INTO public.ai_response_logs (
        session_id, user_id, detected_language, intents,
        retrieved_article_keys, confidence_score, escalated, safety_flagged, latency_ms
    )
    VALUES (
        v_session_id, v_uid, v_lang, v_intents,
        v_article_keys, v_top_score, v_escalated, false, v_latency_ms
    );

    -- Record escalation intent
    IF v_escalated THEN
        INSERT INTO public.ai_escalations (session_id, user_id, payment_order_id, reason, issue_summary, priority, status)
        VALUES (
            v_session_id,
            v_uid,
            v_target_order.id,
            CASE WHEN v_has_primary THEN v_primary.domain_intent ELSE 'unresolved_request' END,
            left(v_raw, 400),
            CASE WHEN v_target_order.status = 'rejected' THEN 'high' ELSE 'normal' END,
            'open'
        );
    END IF;

    RETURN jsonb_build_object(
        'session_id', v_session_id,
        'user_message_id', v_user_msg_id,
        'assistant_message_id', v_assistant_msg_id,
        'reply', v_reply,
        'source', 'ai',
        'engine', 'friday',
        'owner', 'HEAVEN',
        'detected_language', v_lang,
        'trigger_form_type', v_trigger_form,
        'quick_suggestions', to_jsonb(coalesce(v_suggestions, ARRAY[]::text[])),
        'action_cards', v_action_cards
    );
END;
$$;

REVOKE ALL ON FUNCTION public.match_support_assistant(uuid, text, uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.match_support_assistant(uuid, text, uuid, text) TO authenticated;
