-- ============================================================
-- Lawyers AI Mobile - setup Supabase
-- Jalankan sekali di Supabase Dashboard > SQL Editor (project mrurkzuulwfudkwgwgva)
-- Aman dijalankan berulang (idempotent).
-- ============================================================

-- 1) Tabel ratings (dipakai RatingDialog, ContactDialog, ProfilAdvokatFragment)
create table if not exists public.ratings (
    id          uuid primary key default gen_random_uuid(),
    reviewer_id uuid not null references auth.users (id) on delete cascade,
    advokat_id  uuid not null,
    lawyer_id   uuid,
    score       int  not null check (score between 1 and 5),
    comment     text,
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),
    unique (reviewer_id, advokat_id)
);

alter table public.ratings enable row level security;

drop policy if exists "ratings_select_all" on public.ratings;
create policy "ratings_select_all"
    on public.ratings for select
    using (true);

drop policy if exists "ratings_insert_own" on public.ratings;
create policy "ratings_insert_own"
    on public.ratings for insert
    with check (auth.uid() = reviewer_id);

drop policy if exists "ratings_update_own" on public.ratings;
create policy "ratings_update_own"
    on public.ratings for update
    using (auth.uid() = reviewer_id)
    with check (auth.uid() = reviewer_id);

drop policy if exists "ratings_delete_own" on public.ratings;
create policy "ratings_delete_own"
    on public.ratings for delete
    using (auth.uid() = reviewer_id);

grant select on public.ratings to anon, authenticated;
grant insert, update, delete on public.ratings to authenticated;

-- 2) Status ketersediaan advokat (toggle di Dashboard Mitra > Profil)
alter table public.mitra_ahli
    add column if not exists is_available boolean not null default true;

-- 3) Hapus akun permanen dari dalam aplikasi (Profil > Hapus Akun Permanen)
create or replace function public.delete_account()
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    uid uuid := auth.uid();
begin
    if uid is null then
        raise exception 'Sesi tidak valid. Silakan login ulang.';
    end if;

    delete from public.ratings where reviewer_id = uid or advokat_id = uid;
    delete from public.typing_status where user_id = uid or target_id = uid;
    delete from public.messages where sender_id = uid or receiver_id = uid;
    delete from public.pengaduan where reporter_id = uid;
    delete from public.riwayat_konsultasi where user_id = uid;
    delete from public.mitra_ahli where user_id = uid;
    delete from public.profiles where id = uid;

    -- Tabel khusus web; dilewati jika tabel belum ada di project.
    begin
        delete from public.reviews where user_id = uid;
    exception when others then
        null;
    end;

    begin
        delete from public.push_subscriptions where user_id = uid;
    exception when others then
        null;
    end;

    begin
        delete from storage.objects where owner = uid;
    exception when others then
        null;
    end;

    delete from auth.users where id = uid;
end;
$$;

revoke all on function public.delete_account() from public;
grant execute on function public.delete_account() to authenticated;

-- 4) Muat ulang schema cache PostgREST agar tabel/fungsi baru langsung dikenali
notify pgrst, 'reload schema';
