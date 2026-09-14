package com.lowdragmc.entitystudio.core.tags;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * <b>A table of declared tags</b> — the asset an author edits to give a project its vocabulary.
 * Unreal's {@code DefaultGameplayTags.ini}: one {@code +GameplayTagList=(Tag=…, DevComment=…)} per
 * line, plus the redirects ({@code GameplayTagsSettings.h:42-44, 88-105}).
 *
 * <p>Several tables may exist — one per mod, one per pack, one an author made for a boss — and
 * every one of them is read at startup by both sides and folded into {@link GameplayTags}. Text
 * ini was Unreal's choice so that two people adding tags do not conflict on one file; here the same
 * is bought by "as many tables as you like", which also lets a data pack ship one.
 *
 * <p>Immutable value; the editor's document holds a mutable copy and builds one of these to save.
 */
public final class GameplayTagTable {

    /** One declared tag and what it is for. */
    public record Entry(String name, String comment) {
        public Entry {
            name = GameplayTag.canonical(name == null ? "" : name);
            comment = comment == null ? "" : comment;
        }
    }

    /** {@code from} now means {@code to} — see {@link GameplayTags#redirect}. */
    public record Redirect(String from, String to) {
        public Redirect {
            from = GameplayTag.canonical(from == null ? "" : from);
            to = GameplayTag.canonical(to == null ? "" : to);
        }
    }

    public static final GameplayTagTable EMPTY = new GameplayTagTable(List.of(), List.of());

    private final List<Entry> entries;
    private final List<Redirect> redirects;

    public GameplayTagTable(List<Entry> entries, List<Redirect> redirects) {
        List<Entry> kept = new ArrayList<>(entries.size());
        for (Entry entry : entries) {
            if (!entry.name().isEmpty()) {
                kept.add(entry);
            }
        }
        List<Redirect> keptRedirects = new ArrayList<>(redirects.size());
        for (Redirect redirect : redirects) {
            if (!redirect.from().isEmpty() && !redirect.to().isEmpty() && !redirect.from().equals(redirect.to())) {
                keptRedirects.add(redirect);
            }
        }
        this.entries = Collections.unmodifiableList(kept);
        this.redirects = Collections.unmodifiableList(keptRedirects);
    }

    public List<Entry> entries() {
        return entries;
    }

    public List<Redirect> redirects() {
        return redirects;
    }

    public boolean isEmpty() {
        return entries.isEmpty() && redirects.isEmpty();
    }

    /**
     * Declares everything in the table. Redirects first, so that an entry naming an old name is
     * declared under the new one.
     *
     * @param source what the registry records as the declarer — the file's reference
     */
    public void applyTo(String source) {
        for (Redirect redirect : redirects) {
            GameplayTags.redirect(redirect.from(), redirect.to());
        }
        for (Entry entry : entries) {
            GameplayTags.define(entry.name(), entry.comment(), source);
        }
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof GameplayTagTable other && other.entries.equals(entries)
                && other.redirects.equals(redirects);
    }

    @Override
    public int hashCode() {
        return entries.hashCode() * 31 + redirects.hashCode();
    }

    @Override
    public String toString() {
        return entries.size() + " tags, " + redirects.size() + " redirects";
    }
}
