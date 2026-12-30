-- Global leaderboard schema for Supabase (run in the SQL editor).
-- Clients use the publishable (anon) key and can only call the RPC functions.

create table if not exists public.scores (
    player_id uuid not null,
    mode int not null check (mode between 0 and 2),
    name text not null check (char_length(btrim(name)) between 1 and 16),
    score int not null check (score between 0 and 10000),
    primary key (player_id, mode)
);

-- RLS on with no policies: direct table access is denied to API clients.
alter table public.scores enable row level security;
revoke all on table public.scores from anon, authenticated;

-- Keep the player's highest score for each mode.
create or replace function public.submit_score(
    p_id uuid,
    p_name text,
    p_mode int,
    p_score int
)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    v_name text := btrim(coalesce(p_name, ''));
begin
    if p_id is null then
        raise exception 'player_id is required';
    end if;
    if p_mode is null or p_mode < 0 or p_mode > 2 then
        raise exception 'invalid mode';
    end if;
    if char_length(v_name) < 1 or char_length(v_name) > 16 then
        raise exception 'name must be 1-16 characters';
    end if;
    if p_score is null or p_score < 0 or p_score > 10000 then
        raise exception 'invalid score';
    end if;

    insert into public.scores (player_id, mode, name, score)
    values (p_id, p_mode, v_name, p_score)
    on conflict (player_id, mode) do update
    set score = greatest(public.scores.score, excluded.score),
        name = case
            when excluded.score > public.scores.score then excluded.name
            else public.scores.name
        end;
end;
$$;

-- Return name/score pairs ranked highest first for one difficulty; never player_id.
-- The app shows the top 10 and scrolls through the rest.
create or replace function public.top_scores(p_mode int)
returns table (name text, score int)
language sql
stable
security definer
set search_path = public
as $$
    select s.name, s.score
    from public.scores s
    where s.mode = p_mode
    order by s.score desc, s.name asc;
$$;

revoke all on function public.submit_score(uuid, text, int, int) from public;
revoke all on function public.top_scores(int) from public;
grant execute on function public.submit_score(uuid, text, int, int) to anon, authenticated;
grant execute on function public.top_scores(int) to anon, authenticated;
