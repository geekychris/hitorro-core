# The Propaccess path engine (HITORRO-2)

This is the design document for the new path engine added alongside the existing one in
`com.hitorro.util.json.keys.propaccess`. It covers the grammar, the get/set/append/size
semantics under each policy, the new engine's architecture and extension points, and the
compatibility/deviation notes required by the ticket. For benchmark numbers, the defect
catalogue, coverage, and the compatibility run, see
[`path-engine-report.md`](path-engine-report.md).

## 1. Grammar

A path is a dot-separated sequence of segments, each either a **field** (`name`) or an
**indexed** segment (`name[index]`).

- **Segment splitting**: dot-separated, except a `.` inside a `[...]` index does not split
  (`mls[en.US].text` is 2 segments, not 3) — this was HITORRO-1's dot-in-bracket fix, reused by
  both engines (see `Propaccess.parse`, the single tokenizer both `Strategy.LEGACY`/`OPTIMIZED`/
  `NEW` now share — the old two-pass `parseLegacy` tokenizer was retired once
  `PropaccessStrategyEquivalenceTest` proved it byte-identical to the single-pass one; there is
  only one parser left in the codebase).
- **Bracket indexes**: `key[123]` → a numeric index (`isNumeric()==true`, position `123`);
  `key[en]` → a non-numeric, string-valued index.
- **Leading dot**: `.a.b` sets the path's `relative` flag and is stripped before parsing.
- **Empty segment** (`a..b`) and **empty bracket index** (`key[]`) are not rejected at parse
  time. They parse to an empty-name field / a null-valued indexed segment respectively. `get`
  resolves both to `null` under either policy without mutating the tree. `set` under
  `AlwaysCreate` throws for both — a `PropaccessError` ("current key has no name...") for the
  empty segment, and a Jackson `JsonNodeException` ("Illegal index -1...") for the empty bracket
  index against an existing array. No caller in the inventory produces either shape; see the
  defect catalogue (row 2) in the results report.
- **Whitespace**: never trimmed; preserved literally in segment names (`" a . b "` → segments
  `" a "`, `" b "`).
- **Escaping**: none. A literal `\` is just a character in a segment name.
- **Malformed input**: an unterminated or mismatched bracket (`a[1.b`, `a]1[.b`, `a[1]]`) throws
  `com.hitorro.util.json.keys.PropertyException("Unbalanced ")` at construction time, before
  either engine ever runs.

## 2. get/set/append/size semantics

These are identical under both engines (see `path-engine-report.md` §3 for the differential
proof) and under all three `PAContext` implementations shipped in hitorro-core:

- **`PAContext.AlwaysCreate`** (the base `PAContext` class): creates missing intermediate
  objects/arrays on `set`/`append`. Indexing an array past its current length pads with JSON
  `null` up to the target index rather than throwing. `append` always adds to the end regardless
  of any index in the path. `getSize` returns `node.size()` if the path resolves, `0` otherwise.
- **`PAContextNeverCreate`**: overrides node creation to return `null` instead of creating
  anything; `get`/`set`/`append` all stop at the first missing intermediate without mutating the
  tree.
- **`PAContextTyped`** (hitorro-jsontypesystem): a `PAContext` subclass that layers MLS
  (language-indexed) and dynamic-field resolution on top via the same four hook methods
  (`attemptCreation`, `getObjectOrArrayIfMissing`, `translateIndexPos`, `getObjectNode`/
  `getArrayNode`). Because the new engine drives these same hooks through
  `PAContextCreationPolicy` (see §4), `PAContextTyped` works under `Strategy.NEW` with **no code
  changes** — confirmed by running `PAContextTypedTest` and the whole hitorro-jsontypesystem
  suite under both strategies (results report §3).
- **`null` vs "missing"**: both engines treat an explicit JSON `null` and an absent key
  identically everywhere (`PAContext.attemptCreation`'s `node == null || node.isNull()` check).
  There is no separate "explicit null" semantic anywhere in the engine. This is intentional,
  pre-existing behavior, carried forward unchanged.
- **Setting `null`** at the final segment removes the key (`ObjectNode.remove`) rather than
  writing a `NullNode`.

## 3. Thread-safety and caching

The old engine's `Propaccess` is mutable after construction: `append`/`pop`/`setLength` all
mutate `parts`/`length` in place. `JVS.cachedPropaccess` hands out the same cached instance to
every caller under `Strategy.OPTIMIZED` (no copy) relying on the convention that nobody calls
`append`/`pop`/`setLength` on a path obtained from the cache — true today (confirmed by grep
across all six repos) but enforced by nothing in the type system. Under `Strategy.LEGACY`, every
cache hit pays a full defensive deep copy (`copyToDepth`) instead.

The new engine makes the cache-sharing invariant structural: `Propaccess` lazily compiles its
`Part[]` into an immutable `CompiledPath` (`Propaccess.compiled()`), cached on the instance and
invalidated (set back to `null`, not mutated) by every method that changes `parts`/`length`.
Reading `compiled()` from any number of threads concurrently is always safe — it either returns
the current immutable snapshot or triggers one harmless, idempotent rebuild — and a mutator
thread's `append`/`pop` can run concurrently with other threads' `get`/`set` without ever handing
a reader a torn or partially-built path. See `PropaccessCacheConcurrencyTest`.

Invalidation by `Propaccess`'s own methods is not the whole story: a `Part` is mutable in place
(`Part.setIndex`, `Part.setValue`) without its `Propaccess` knowing. The projector
(`ExecutionNode.projectRow` in hitorro-jsontypesystem) iterates a multi-valued field exactly that
way — append an `IndexedPart` with an empty index, `getSize`, then `setIndex(i)` on the same `Part`
for each element. So `compiled()` reuses the cached `CompiledPath` only while
`CompiledPath.matches(parts, length, relative)` holds (each `Segment` still equal to its `Part` as
it stands now) and rebuilds it otherwise. Before that check (HITORRO-5) the NEW engine kept the
empty index from the `getSize` call, read every element at index -1 and dropped every
multi-valued field from projections. See `PropaccessMultiValuedEngineTest`.

This guarantee is scoped to `compiled()` specifically: its `compiled` field is `volatile` and is
always replaced, never mutated in place, which is what gives it a real JMM happens-before story.
`length`/`parts` themselves are still plain fields, so a direct call to `length()` or `get(index)`
from one thread while another thread's `append`/`pop` is in flight is a benign data race, not a
guaranteed-consistent read — the realistic worst case is observing a value from just before or
just after the mutation (never a torn write, since array growth never shrinks capacity and pop
never nulls an element), not corruption or a crash. No caller in the inventory does this today;
if one ever needs to, read through `compiled()` instead of `length()`/`get(index)` directly.

`PropaccessComp` (used to order paths, e.g. in `PropaccessTest`) is unchanged: a comparator that
is not antisymmetric when comparing an indexed and a non-indexed part (both directions report
"less than") — pre-existing, pinned by `PropaccessCharacterizationTest`, not fixed (out of
scope — see the results report's deviations table, which is empty: no behavior changed here).

## 4. The new engine's architecture

```
Propaccess (facade, unchanged public API)
  ├─ parts: Part[]            (unchanged; still built by parse(); PAContextTyped etc. still
  │                            read this directly via Propaccess.get(int))
  └─ compiled: CompiledPath   (NEW; lazy, immutable, invalidated-not-mutated)
                 │
                 ▼
         CompiledPath = Segment[] + relative flag   (immutable)
                 │
                 ▼
            PathEngine.getSet(..., CompiledPath, Propaccess pa, CreationPolicy<N>, NodeAccess<N>, ...)
                 │                                        │              │
                 │                                        │              └─ NodeAccess<N>: read/write the tree
                 │                                        └─ CreationPolicy<N>: what to create when missing
                 ▼
         same traversal decisions as the old engine's getSetOld, over Segment instead of Part
```

- **`Segment`** (`Segment.java`) — one compiled grammar element: field or index (numeric,
  string, or null-valued), as a single monomorphic final class with a `Kind` tag, rather than
  the `Part`/`IndexedPart` class hierarchy. A hot loop over `Segment[]` is a monomorphic call
  site; `Part[]` mixing `Part` and `IndexedPart` is polymorphic. `Segment` only carries what
  `PathEngine` needs for its own branching — it is not a `Part` replacement for policy hooks:
  those still take the original `Propaccess`/`Part` (see below), so `PAContextTyped` never has
  to change.
- **`CompiledPath`** (`CompiledPath.java`) — an immutable `Segment[]` plus the relative flag.
  Built once per shape change of a `Propaccess` (`CompiledPath.compile(Part[], length, relative)`),
  or directly from hand-built `Segment`s via `CompiledPath.of(Segment[], relative)` — the latter
  is how a caller can drive `PathEngine` without ever constructing a `Propaccess` at all (used by
  `CustomBackendExtensibilityTest`).
- **`NodeAccess<N>`** (`NodeAccess.java`, `JacksonNodeAccess.java`) — the backend: everything
  `PathEngine` needs to read and write one node type `N`. `JacksonNodeAccess` is the only
  shipped implementation (Jackson `JsonNode`); every method is the exact Jackson call the old
  engine makes inline, moved behind an interface. A new backend (a plain `Map`/`List` tree, a
  protobuf message, ...) implements this interface with zero changes to `PathEngine` or any
  other core class.
- **`CreationPolicy<N>`** (`CreationPolicy.java`, `PAContextCreationPolicy.java`) — decides what
  (if anything) to materialize when a node is missing. `PAContextCreationPolicy` adapts an
  existing `PAContext` by forwarding both of its public hook methods
  (`getObjectOrArrayIfMissing`, `translateIndexPos`) verbatim — the policy instance is built
  **once per `PAContext`** (`PAContext.asCreationPolicy()`, cached as a field) rather than once
  per call, which matters: an early JMH run caught a 16 B/op allocation from constructing a new
  adapter on every `get`/`set` before this caching was added. A backend that was never
  Jackson-shaped implements `CreationPolicy<N>` directly instead of going through `PAContext` at
  all (again, see `CustomBackendExtensibilityTest`).
- **`PathEngine`** (`PathEngine.java`) — the evaluator: the same traversal `Propaccess.getSetOld`
  performs, rewritten once over `Segment`/`NodeAccess`/`CreationPolicy` instead of
  `Part`/inline-Jackson-casts/`PAContext`. Two differences from the old code, both
  behavior-preserving (see the results report's defect catalogue, rows 3–4): the old engine's
  `if (true/*!previousIsArray(i)*/)` always ran its own if-branch (the condition was hardcoded
  `true`, so the `else` was unreachable); `PathEngine` has no such branch — it always does what
  that if-branch did. The old engine's "XXX is this really an alternative..." comment flagged a
  structuring doubt, not a second code path; `PathEngine` keeps the one order that already ran,
  without the doubt.

## 5. The switch

`Propaccess.Strategy` has three values:

- `LEGACY`, `OPTIMIZED` — both select the old engine (`Propaccess.getSetOld`). Kept as two
  accepted property values only so no deployed `-Dhitorro.propaccess.strategy=...` setting
  breaks; internally there is only one construction path and one get/set algorithm behind them
  now.
- `NEW` — selects the new engine (`Propaccess.getSetNew` → `PathEngine`).

The starting value is read once at class-init from `-Dhitorro.propaccess.strategy`
(case-insensitive); unset or unrecognized defaults to `LEGACY`. `Propaccess.setStrategy(Strategy)`
changes it while the JVM runs (for example from an app's admin endpoint); the value lives in an
`AtomicReference` read on every get/set, so the next call on any thread uses the new engine and
calls already running finish on the old one. Nothing is rebuilt: both engines use the same parsed
`Propaccess`, and the NEW engine compiles its path lazily. `Propaccess.getStrategy()` exposes the
current value so other code (e.g. `JVS.cachedPropaccess`) can make the same choice without
re-reading the property.

**To run both side by side**: run the same build/tests twice, once with no system property (or
`-Dhitorro.propaccess.strategy=LEGACY`/`OPTIMIZED`) and once with
`-Dhitorro.propaccess.strategy=NEW`, or switch with `Propaccess.setStrategy` between runs in one
JVM. There is no per-call override — the choice is JVM-wide. Test
code that needs both engines in the same JVM run (the differential/property-based/benchmark
suites) bypasses the system property entirely and calls the package-visible `getSetOld`/
`getSetNew` methods directly — the same pattern HITORRO-1 used for `parseLegacy`/`parseOptimized`
before parsing was unified.

**Default**: stays on the old engine (`LEGACY`) after this change, regardless of the benchmark
result (see the results report). Flipping the default is a later, separate change.

## 6. Extensibility, proven

`CustomBackendExtensibilityTest` walks a plain `Map<String,Object>`/`List<Object>` tree — not
Jackson's `JsonNode` — through `PathEngine`, using a test-only `NodeAccess<Object>` and
`CreationPolicy<Object>` that never reference `PAContext` or any Jackson type. No core class
changes to support it. This is the proof the ticket asks for that a new backend (or, with a
custom `Segment`-producing `CompiledPath.of` call, a new segment kind) plugs in at the documented
extension points without touching `PathEngine`, `Propaccess`, or `PAContext`.

## 7. Compatibility notes and deviations

100% behavior-compatible by construction and by test (differential + property-based, see the
results report). The only two differences from the old engine's exact internal code structure —
removing the dead `previousIsArray` branch and the "XXX" ordering comment — are **not** behavior
changes: both are confirmed identical to the old engine's actual (dead-branch-free) output by the
differential suite. **No Chris-approved deviation exists**; the deviations table in the results
report is empty, as anticipated in the approved plan. If future testing (the jqwik corpus, or a
caller not in today's inventory) surfaces a real behavioral difference, that is a new finding
requiring its own decision before any fix lands — the ticket's standing rule, not something this
document pre-empts.
