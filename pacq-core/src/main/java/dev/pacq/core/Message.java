/*
 * Copyright 2026 the pacq authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.pacq.core;

import io.vavr.Lazy;
import io.vavr.collection.List;
import io.vavr.control.Option;
import org.jspecify.annotations.NullMarked;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * An immutable, phantom-typed snapshot of a payment-protocol message, holding field values
 * indexed by {@link FieldId} and accessible through compile-time-safe, {@link Option}-returning
 * typed getters.
 *
 * <p>Instances are produced by {@link MessageBuilder#build()} and {@link PacqSpec#parse(PacqBuf)},
 * and by the methods of this class that change a field; no public constructor is provided. The
 * phantom type parameter {@code S} scopes every field access at compile time — a key typed for
 * {@code S} or any supertype of {@code S} is accepted; a sibling- or unrelated-spec key is a compile
 * error.
 *
 * <p><strong>Field value model.</strong> Every stored field value is held internally as a
 * Vavr {@link Lazy}{@code <Object>}. {@link MessageBuilder#withField}, the {@link #with} wither and
 * {@link PacqSpec#parse(PacqBuf)} wrap an already-computed value in a constant supplier —
 * effectively free. The parser decodes every field while it reads it, so {@link #get} runs no
 * codec. The package-private constructor also accepts a slot that computes its value on the first
 * {@link #get}; the result is memoized for all subsequent accesses
 * (memoization applies to successful evaluation only; a supplier that throws is re-invoked on the
 * next access, as Vavr {@link Lazy} does not cache exceptions).
 *
 * <p><strong>Order and repeats.</strong> The fields keep their order: the wire order in a parsed
 * message, the order of the builder calls in a built one. A field that repeats is held once per
 * {@linkplain FieldId#occurrence() occurrence}; {@link #getAll} returns all of them.
 *
 * <p><strong>Null-value policy.</strong> {@code null} values are rejected at the point of
 * insertion ({@link MessageBuilder#withField}, {@link #with}). A {@link Lazy} supplier
 * injected via the package-private constructor that evaluates to {@code null} is also rejected
 * at read time: {@link #get} and {@link #navigate} throw {@link NullPointerException} naming the
 * violated invariant. {@link Option} semantics are therefore crisp: {@link Option#some(Object)}
 * means "present and non-null"; {@link Option#none()} means "not present". Storing {@code null}
 * to represent absence would produce an ambiguous {@code Some(null)}, which this class forbids.
 *
 * <p><strong>Absent-key no-op contract for {@code withFieldTransform}.</strong> Calling
 * {@link #withFieldTransform} on a key that is not present in this message is a no-op: the
 * transform function is NOT invoked and this message is returned. This avoids passing
 * {@code null} to the function. {@link #without} and {@link #withoutAll} treat an absent field the
 * same way: the message stays as it is.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use. The underlying {@link Lazy}
 * memoization is itself thread-safe (Vavr guarantees at-most-once evaluation of successful
 * results under concurrent access; a throwing supplier may be re-invoked by any thread
 * after a failure, as Vavr {@link Lazy} does not cache exceptions). Once a {@code Message}
 * is safely published (e.g., via a {@code final} field or a happens-before edge), any number
 * of threads may call {@link #get} concurrently.</p>
 *
 * @param <S> the specification type this message is scoped to (phantom — not reified at runtime).
 */
@NullMarked
public final class Message<S> {

    /**
     * Internal field map: {@link FieldId} to a memoized {@link Lazy} value slot.
     * Already-computed values are wrapped via {@code Lazy.of(() -> value)}.
     *
     * <p>Stored as an unmodifiable copy in field order; never exposed directly.</p>
     */
    private final Map<FieldId, Lazy<Object>> fields;

    /**
     * Package-private constructor consumed by {@link MessageBuilder#build()} and by
     * package-internal paths (e.g., the parser pipeline, and tests that inject
     * a counting {@link Lazy} to verify memoization behaviour).
     *
     * @param fields the field map to snapshot; defensively copied into an unmodifiable map that
     *               keeps its iteration order.
     */
    Message(Map<FieldId, Lazy<Object>> fields) {
        Map<FieldId, Lazy<Object>> copy = new LinkedHashMap<>(fields);
        copy.forEach((id, slot) -> {
            Objects.requireNonNull(id, "field id");
            Objects.requireNonNull(slot, "field slot");
        });
        this.fields = Collections.unmodifiableMap(copy);
    }

    // -----------------------------------------------------------------------
    // Typed access
    // -----------------------------------------------------------------------

    /**
     * Returns the value associated with {@code key} in this message, or {@link Option#none()}
     * if the key is not present.
     *
     * <p>For a field that repeats, an ordinary key returns the first occurrence and
     * {@link FieldKey#occurrence(int)} gives the key of another one.
     *
     * <p>The value of a parsed or a built message is already decoded, so this method runs no codec.
     * See the field value model of this class.
     *
     * <p>The {@code ? super S} lower bound on {@code key} means that a key typed for {@code S}
     * itself, or any supertype of {@code S}, is accepted at compile time. A key typed for an
     * unrelated or sibling spec is a compile error — the type system enforces field-access
     * discipline without any runtime check.
     *
     * @param <T> the value type projected by {@code key}.
     * @param key the field key; must not be {@code null}.
     * @return {@link Option#some(Object)} with the value if present,
     *         {@link Option#none()} if absent. Never {@code null}; never a JDK {@code Optional}.
     * @throws NullPointerException if {@code key} is {@code null}, or if the lazy supplier
     *         evaluates to {@code null} (decoded field values must not be null).
     */
    @SuppressWarnings("unchecked")
    public <T> Option<T> get(FieldKey<? super S, T> key) {
        Objects.requireNonNull(key, "key");
        Lazy<Object> slot = fields.get(key.id());
        if (slot == null) {
            return Option.none();
        }
        return Option.some((T) decode(key.id(), slot));
    }

    /**
     * Returns the values of all occurrences of the field {@code key} names, in field order.
     *
     * @param <T> the value type projected by {@code key}.
     * @param key the field key; which occurrence it names does not matter; must not be {@code null}.
     * @return the values; empty when the field is absent.
     * @throws NullPointerException if {@code key} is {@code null}.
     */
    @SuppressWarnings("unchecked")
    public <T> List<T> getAll(FieldKey<? super S, T> key) {
        Objects.requireNonNull(key, "key");
        return List.ofAll(fields.entrySet())
                .filter(entry -> isSameField(entry.getKey(), key.id()))
                .map(entry -> (T) decode(entry.getKey(), entry.getValue()));
    }

    /**
     * Returns the ids of all fields this message holds, in field order: the wire order for a parsed
     * message, the order in which {@link MessageBuilder#withField} added them for a built one. A field
     * added by {@link #with} comes last; a replaced one keeps its place, and {@link #without} does not
     * change the order of the others.
     *
     * @return the ids, one per occurrence; empty for an empty message.
     */
    public List<FieldId> fieldIds() {
        return List.ofAll(fields.keySet());
    }

    private static Object decode(FieldId id, Lazy<Object> slot) {
        return Objects.requireNonNull(slot.get(), () -> "decoded field value must not be null (field: " + id + ")");
    }

    // -----------------------------------------------------------------------
    // Ad-hoc untyped navigation
    // -----------------------------------------------------------------------

    /**
     * Resolves a field by identity path, returning its raw stored value without applying the
     * phantom-{@code T} cast, descending across {@code childFormat} boundaries when the path has
     * more than one segment.
     *
     * <p>Segment 0 is resolved against this message's own field map. If exactly one segment was
     * given, its (non-null) raw value is returned. If more segments remain, the resolved value
     * must itself be a {@code Message} for the path to continue: {@code navigate(tail)} is
     * recursed on it, so a {@code childFormat}-typed intermediate segment transparently descends
     * into the nested message. Any unresolvable segment — an absent {@link FieldId}, or a
     * non-{@code Message} value with segments remaining — returns {@link Option#none()}; this
     * method never throws for an absent or non-descendable segment.
     *
     * <p>The no-null-value invariant (a decoded field value must never be {@code null}) is
     * enforced at every hop via a single guard, applied uniformly regardless of path length.
     *
     * <p>An empty path ({@code navigate()}) returns {@link Option#none()}.
     *
     * @param path one or more {@link FieldId}s identifying the target field, possibly crossing
     *             {@code childFormat} boundaries; must not be {@code null} (individual elements
     *             must not be {@code null} either).
     * @return {@link Option#some(Object)} with the raw value if the full path resolves,
     *         {@link Option#none()} otherwise.
     * @throws NullPointerException if {@code path} is {@code null}, or if any element of
     *         {@code path} is {@code null}, or if a resolved slot's decoded value is {@code null}.
     */
    public Option<Object> navigate(FieldId... path) {
        Objects.requireNonNull(path, "path");
        for (FieldId element : path) {
            Objects.requireNonNull(element, "path element");
        }
        if (path.length == 0) {
            return Option.none();
        }

        Lazy<Object> slot = fields.get(path[0]);
        if (slot == null) {
            return Option.none();
        }
        Object decoded = decode(path[0], slot);

        if (path.length == 1) {
            return Option.some(decoded);
        }
        if (decoded instanceof Message<?> nested) {
            FieldId[] tail = Arrays.copyOfRange(path, 1, path.length);
            return nested.navigate(tail);
        }
        return Option.none();
    }

    // -----------------------------------------------------------------------
    // Immutable withers
    // -----------------------------------------------------------------------

    /**
     * Returns a new {@code Message<S>} that is identical to this one except that the field
     * identified by {@code key} holds {@code value}. The original message is not modified.
     *
     * <p>If a field with the same {@link FieldId} already exists it is replaced; otherwise
     * a new entry is added. The value is stored as it is.
     *
     * <p>The {@code ? super S} lower bound mirrors {@link #get}.
     *
     * @param <T>   the value type projected by {@code key}.
     * @param key   the field key; must not be {@code null}.
     * @param value the new field value; must not be {@code null} (null would produce
     *              an ambiguous {@code Some(null)} — see class-level null-value policy).
     * @return a new immutable {@code Message<S>} with the change applied.
     * @throws NullPointerException if {@code key} or {@code value} is {@code null}.
     */
    public <T> Message<S> with(FieldKey<? super S, T> key, T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        Map<FieldId, Lazy<Object>> copy = new LinkedHashMap<>(fields);
        copy.put(key.id(), Lazy.of(() -> value));
        return new Message<>(copy);
    }

    /**
     * Returns a new {@code Message<S>} in which the field identified by {@code key} has been
     * transformed by {@code fn}. The original message is not modified.
     *
     * <p><strong>Absent-key behaviour:</strong> if the key is not present in this message,
     * {@code fn} is NOT invoked and this method returns this message (a no-op). This avoids
     * passing {@code null} to the function.
     *
     * <p>If the key is present, {@code fn} is applied to the current value, and a new
     * {@code Message<S>} with the transformed value is returned.
     *
     * @param <T> the value type projected by {@code key}.
     * @param key the field key; must not be {@code null}.
     * @param fn  the transform function; must not be {@code null}. Not invoked if the field
     *            is absent.
     * @return a new immutable {@code Message<S>} with the transformation applied, or this
     *         message if the key is absent.
     * @throws NullPointerException if {@code key} or {@code fn} is {@code null}, or if the
     *         transform function returns {@code null} (transform results must not be null, as that
     *         would violate the no-null-values invariant).
     */
    public <T> Message<S> withFieldTransform(FieldKey<? super S, T> key, Function<? super T, ? extends T> fn) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(fn, "fn");
        Option<T> current = get(key);
        if (current.isEmpty()) {
            return this;
        }
        T transformed = fn.apply(current.get());
        Objects.requireNonNull(transformed, "transform result must not be null");
        return with(key, transformed);
    }

    /**
     * Returns a message without the one occurrence of a field that {@code key} names. The original
     * message is not modified.
     *
     * <p>An ordinary key names the first occurrence, {@link FieldKey#occurrence(int)} another one. The
     * higher occurrences of the same field move down by one, so {@link #get} with the same key returns
     * the value that came after the removed one. All fields keep their order. No value is read.
     *
     * <p><strong>Absent field:</strong> the message stays as it is; this is not an error.
     *
     * <p>A field of a nested message is removed with {@link #withFieldTransform}:
     * <pre>{@code
     * message.withFieldTransform(CHIP, chip -> chip.without(TAG))
     * }</pre>
     *
     * <p>Only the field is removed. A bitmap or a length that a format computes when it writes is
     * right again; a MAC in the message is <strong>not</strong> computed again and no longer matches.
     *
     * @param key the key of the occurrence to remove; must not be {@code null}.
     * @return the message without it, or this message if it does not hold that occurrence.
     * @throws NullPointerException if {@code key} is {@code null}.
     * @see #withoutAll(FieldKey)
     */
    public Message<S> without(FieldKey<? super S, ?> key) {
        FieldId removed = Objects.requireNonNull(key, "key").id();
        return keepOnly(id -> !id.equals(removed), removed);
    }

    /**
     * Returns a message without any occurrence of the field {@code key} names. The original message is
     * not modified, the other fields keep their order and no value is read.
     *
     * <p>An absent field and a MAC are treated as in {@link #without}.
     *
     * @param key the key of the field; which occurrence it names does not matter; must not be
     *            {@code null}.
     * @return the message without the field, or this message if it does not hold the field.
     * @throws NullPointerException if {@code key} is {@code null}.
     */
    public Message<S> withoutAll(FieldKey<? super S, ?> key) {
        FieldId removed = Objects.requireNonNull(key, "key").id();
        return keepOnly(id -> !isSameField(id, removed), removed);
    }

    /** Keeps the matching fields and closes the gap in the numbering that {@code removed} leaves. */
    private Message<S> keepOnly(Predicate<FieldId> kept, FieldId removed) {
        Map<FieldId, Lazy<Object>> rest = new LinkedHashMap<>();
        fields.forEach((id, slot) -> {
            if (kept.test(id)) {
                boolean moves = isSameField(id, removed) && id.occurrence() > removed.occurrence();
                rest.put(moves ? id.withOccurrence(id.occurrence() - 1) : id, slot);
            }
        });
        return rest.size() == fields.size() ? this : new Message<>(rest);
    }

    private static boolean isSameField(FieldId one, FieldId other) {
        return one.withOccurrence(1).equals(other.withOccurrence(1));
    }

    // -----------------------------------------------------------------------
    // Object methods
    // -----------------------------------------------------------------------

    /**
     * Returns a string representation of this message, listing only the field IDs (not values)
     * to avoid leaking sensitive field content.
     *
     * @return a string of the form {@code Message[fields=[id1, id2, ...]]} with IDs in
     *         field order.
     */
    @Override
    public String toString() {
        return "Message[fields=" + fields.keySet() + "]";
    }
}
