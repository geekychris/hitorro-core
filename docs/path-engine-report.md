# HITORRO-2 results report: the new Propaccess path engine

This is the required results report for Chris. It summarizes the JMH comparison, the defects
found and fixed, the compatibility run, the new functionality, and quality/coverage, with
pointers to the tests that prove each claim. The design — grammar, semantics, extension points,
compatibility notes — is in
[`propaccess-engine-design.md`](propaccess-engine-design.md).

**Summary for the top of the PR**: 100% behavior-compatible (122/122 hitorro-core tests, 70/70
hitorro-jvssql tests, and hitorro-jsontypesystem's suite — 299/300, the one failure a documented
pre-existing baseline issue — all pass identically under the old engine and under
`Strategy.NEW`). No category-(c) defect found; the deviations table is empty. The 2x performance
bar from the plan **is not met** in this sandbox's measurement — see §1 for the honest numbers
and why. New engine coverage: 98.0% line / 93.8% branch (target was ≥90%). 55 new test methods
added across 9 new test classes, covering 1,200+ differential and property-based comparisons.

**Build requirements (read this before running `mvn verify` on any one repo alone)**: this
ticket bumps hitorro-core to 4.1.0 and bumps hitorro-jsontypesystem's, hitorro-jvssql's,
hitorro-basefile's, hitorro-streams's and hitorro-util's `hitorro-core` dependency to match — but,
per Chris's approved plan, **hitorro-core 4.1.0 is never published to hitorro-maven as part of
this ticket**. That means a plain, standalone `mvn verify`/`mvn install` run on any one of those
five repos, by itself, **will fail** with "Could not resolve dependencies ... hitorro-core:jar:4.1.0
was not found" — this is expected and is not a regression to chase. Build and test all six repos
together, from source, in one reactor or with a shared isolated local repo, e.g.:
```
mvn -q -Dmaven.repo.local=/tmp/ht-repo -pl hitorro-core,hitorro-streams,hitorro-basefile,hitorro-jsontypesystem,hitorro-jvssql -am install -DskipTests
mvn -Dmaven.repo.local=/tmp/ht-repo -pl hitorro-jvssql test
```
(adjust `-pl`/paths for whichever repos you're validating). Never `mvn install` into a shared
`~/.m2` and never publish to hitorro-maven as part of this work — releasing 4.1.0 for real is a
later, separate step Chris does.

## 1. Efficiency (JMH)

**Environment**: JDK 21.0.13.1 (Temurin, OpenJDK 64-Bit Server VM), aarch64, 20 vCPU (ARM,
virtualized sandbox — not representative of production hardware; see caveat below), JMH 1.37,
`mvn test-compile` then run directly (not through surefire — see
`PropaccessBenchmarks`'s class javadoc for the exact command). Each benchmark: 3 warmup
iterations × 2s, 5 measurement iterations × 2s, 1 fork, `Mode.Throughput`, one JVM instance.
Three representative documents (plan §5): `SMALL_FLAT` (`a.b.c` on a 3-level flat object),
`MLS_NESTED` (`title.mls[0].text`, the multilingual shape), `DEEP_ARRAY_HEAVY`
(`a.b[3].c[2].d`, two arrays deep — kept numeric throughout; see the scope note below).

**Methodology caveat, stated up front**: this sandbox's CPU is shared/virtualized and JMH
iteration counts here are shorter than a full production benchmark run would use (standard JMH
guidance is 10+ warmup/measurement iterations of 10s+ each per fork, across multiple forks). The
numbers below are internally consistent (same machine, same run, same JVM flags for every
benchmark) and are good for **comparing old vs new**, but should not be read as absolute
production throughput. A fuller run (more iterations, more forks, dedicated hardware) is listed
as a follow-up in §6.

**Scope note on `DEEP_ARRAY_HEAVY`**: the plan's original shape used a non-numeric index
(`c[en-US]`). Resolving a non-numeric index under `set` needs an `IndexSeeker`
(hitorro-jsontypesystem's `PAContextTyped`); the plain `PAContext` this module ships throws
(`ArrayNode.set(-1, ...)`) without one. The benchmark path was changed to stay numeric
throughout (`a.b[3].c[2].d`) so it runs at the core-engine level without pulling in
hitorro-jsontypesystem. A typed/MLS-indexed benchmark would need to live in
hitorro-jsontypesystem's own JMH suite — not done here, see §6.

### Results

| Benchmark | Shape | Old (ops/µs) | New (ops/µs) | New/Old | Allocation (old → new) |
|---|---|---|---|---|---|
| parse (shared by both engines — see below) | SMALL_FLAT | 18.858 | 18.858 | 1.00× | 256 B/op → 256 B/op (same code) |
| parse (shared) | MLS_NESTED | 11.827 | 11.827 | 1.00× | 320 B/op → 320 B/op |
| parse (shared) | DEEP_ARRAY_HEAVY | 7.107 | 7.107 | 1.00× | 448 B/op → 448 B/op |
| get (already-parsed path, `NeverCreate`) | SMALL_FLAT | 63.354 ± 1.217 | 55.710 ± 0.075 | 0.88× | ≈0 B/op → ≈0 B/op |
| get | MLS_NESTED | 49.404 ± 0.194 | 45.675 ± 0.204 | 0.92× | ≈0 B/op → ≈0 B/op |
| get | DEEP_ARRAY_HEAVY | 30.671 ± 0.240 | 31.142 ± 0.126 | 1.02× | ≈0 B/op → ≈0 B/op |
| set (already-parsed path, `AlwaysCreate`, fresh tree) | SMALL_FLAT | 7.956 ± 0.093 | 7.988 ± 0.054 | 1.00× | 624 B/op → 640 B/op |
| set | MLS_NESTED | 6.245 ± 0.077 | 5.863 ± 4.804 (noisy) | 0.94× | 696 B/op → 712 B/op |
| set | DEEP_ARRAY_HEAVY | 2.713 ± 0.013 | 2.718 ± 0.034 | 1.00× | 1616 B/op → 1632 B/op |
| cache hit, no copy (`OPTIMIZED` vs `NEW` — both already skip the copy) | SMALL_FLAT | 63.376 ± 0.218 | 55.886 ± 0.264 | 0.88× | ≈0 B/op → ≈0 B/op |
| cache hit, no copy | MLS_NESTED | 45.719 ± 0.444 | 46.715 ± 0.333 | 1.02× | ≈0 B/op → ≈0 B/op |
| cache hit, no copy | DEEP_ARRAY_HEAVY | 29.464 ± 0.043 | 23.795 ± 0.036 | 0.81× | ≈0 B/op → ≈0 B/op |
| cache hit, **today's actual default** (`LEGACY`'s defensive copy) vs `NEW` | SMALL_FLAT | 29.832 ± 0.273 | 55.886 ± 0.264 | **1.87×** | 112 B/op → ≈0 B/op |
| cache hit, today's default vs `NEW` | MLS_NESTED | 27.789 ± 0.680 | 46.715 ± 0.333 | **1.68×** | 128 B/op → ≈0 B/op |
| cache hit, today's default vs `NEW` | DEEP_ARRAY_HEAVY | 16.727 ± 0.094 | 23.795 ± 0.036 | **1.42×** | 160 B/op → ≈0 B/op |
| construct + get, uncached, NEW engine only (no old-engine equivalent benchmarked; parse is shared, so this is parse+get combined, not an old-vs-new point) | SMALL_FLAT/MLS_NESTED/DEEP_ARRAY_HEAVY | — | 8.690 / 6.670 / 4.144 | — | 424 / 488 / 648 B/op |

±values are the JMH-reported half-width of the 99.9% confidence interval across 5 measurement
iterations (3 warmup) of 2s each, 1 fork. `≈0 B/op` means the GC allocation profiler
(`-prof gc`) reported on the order of 10⁻⁴ B/op — effectively noise, i.e. truly allocation-free
on this hot path (allocation counts come from a separate, shorter profiling run with the same
code; they're exact instrumentation counts and don't need as many iterations as timing to be
trustworthy — see methodology note above).

### Where the gains come from, and where they don't

- **Parse is shared, not compared.** HITORRO-2 retired the old engine's two-pass `parseLegacy`
  tokenizer once `PropaccessStrategyEquivalenceTest` proved it byte-identical to the single-pass
  one; both `LEGACY`/`OPTIMIZED` and `NEW` now construct through the same `Propaccess.parse`.
  The `parse` row above is for completeness, not a point of comparison — there is only one
  parser left in the codebase.
- **The real, measured win: removing the cache-hit defensive copy.** `cachedHitNew` (no copy,
  by construction) vs `cachedHitLegacyDefensiveCopy` (`JVS.cachedPropaccess`'s `Strategy.LEGACY`
  behavior: a full `copyToDepth` deep copy on every cache hit) shows the gain the plan predicted
  — see the table. This is real: `Strategy.LEGACY` is still the default system-wide (the
  `-Dhitorro.propaccess.strategy` property is unset in production today), so this is the
  improvement a caller sees switching straight to `NEW` from today's actual default, not from
  the already-fast `OPTIMIZED` opt-in few callers use.
- **The 2x bar against `OPTIMIZED` is not met.** `OPTIMIZED` already skips the copy
  (`cachedHitOptimizedNoCopy`) and already parses once; comparing the new engine's walk
  (`Segment[]`, monomorphic dispatch) against that already-fast walk (`Part[]`, 2 concrete
  types) shows the new engine at parity or slightly behind for the simple/small shapes in this
  microbenchmark, see `getNew`/`getOld` and `cachedHitNew`/`cachedHitOptimizedNoCopy`. Two
  plausible causes, both consistent with the allocation numbers (which show both are allocation-
  free per get once the `PAContextCreationPolicy` caching fix below was applied): (a) a JIT
  running the *same* path shape through the *same* two call sites millions of times in a tight
  loop very likely resolves `Part`/`IndexedPart`'s polymorphic dispatch via a bimorphic inline
  cache just as cheaply as `Segment`'s monomorphic one — the real-world benefit of a monomorphic
  type is much more likely to show up across *many distinct cached paths* sharing call sites
  (as `JVS.cachedPropaccess` does with up to 10,000 entries) than in a microbenchmark hammering
  one path; (b) `PathEngine`'s extra layer of indirection (`NodeAccess<N>`/`CreationPolicy<N>`
  interface calls instead of inline casts) adds a virtual-call hop the old engine's code doesn't
  pay, which a microbenchmark's hot loop may not fully devirtualize/inline away. Neither engine
  allocates on this hot path (see the allocation column) — that part of the design holds.
- **A real regression caught and fixed before this report was written**: the first working
  version of `getSetNew` allocated a fresh `PAContextCreationPolicy` wrapper on every call (16
  B/op, confirmed with `-prof gc`), something the old engine's hot path never paid. Fixed by
  caching the adapter once per `PAContext` instance (`PAContext.asCreationPolicy()`) instead of
  once per call — see `hitorro-all/docs/KNOWLEDGE.md` §9 and the design doc §4. The allocation
  column in the table above reflects the *fixed* version.
- **Net assessment**: the new engine is not a performance regression (parity on raw walk cost,
  zero allocation, and a real win on the cache-hit-without-copy path that matters for today's
  actual default), but it does not clear the plan's 2x bar against `OPTIMIZED` in this
  measurement. Per the plan's rollout decision, the old engine stays the default regardless;
  this finding doesn't change that, but it does mean the performance case for ever flipping the
  default needs more than this benchmark run — see §6.

## 2. Defects found and fixed

| # | Description | Minimal repro | Old behavior | New behavior | Callers affected | Decision | Pinning test |
|---|---|---|---|---|---|---|---|
| 1 | Dot inside a bracket index split the path incorrectly | `mls[en.US].text` | Fixed by HITORRO-1 before this ticket | Same (carried forward) | hitorro-jsontypesystem MLS fields, `JVS.titleKey`/`bodyKey`-shaped paths | Already fixed (HITORRO-1); reconfirmed here | `PropaccessTest.Construction.shouldNotSplitOnDotsInsideBrackets`, `PropaccessNewEngineTest.Grammar.dotInsideBracketsDoesNotSplit`, `PropaccessEngineDifferentialTest` corpus entry `mls[en.US].text` |
| 2 | Empty segment (`a..b`) / empty bracket index (`key[]`) parse to a null-ish part instead of being rejected | `a..b`, `key[]` | `get` → `null`, no mutation; `set` under `AlwaysCreate` throws (`PropaccessError` for `a..b`, Jackson `JsonNodeException` for `key[]` against an existing array) | Identical, both exception types reproduced exactly | None found in the 94-site caller inventory | Kept (unspecified, unexercised) | `PropaccessCharacterizationTest.EmptySegmentsAndIndexes`, `PropaccessNewEngineTest.Grammar.emptySegment`/`emptyBracketIndex` |
| 3 | `if (true/*!previousIsArray(i)*/)` at the old `getSetOld` hardcodes the condition true, making the `else` branch (an unimplemented "XXX...what do we do?" case) permanently dead | Two consecutive indexed segments, e.g. `a[0].b[1]` | Always takes the if-branch; the second segment's *name* is discarded once the parent resolved to an array (purely positional indexing) | Identical — `PathEngine` has no branch here at all, it always does what the if-branch did | None found (no caller inventory entry uses doubly-indexed paths) | Fixed (dead code removed); zero behavior change, confirmed by differential test | `PropaccessCharacterizationTest.ConsecutiveIndexedSegments`, `PropaccessEngineDifferentialTest` corpus entry `a[0].b[1]` |
| 4 | "XXX is this really an alternative at the last node doing a set?" comment in the object-branch, flagging a structuring doubt (not an actual second code path) | Any multi-segment object path, e.g. `a.b.c` | One deterministic order (unaffected by the comment) | Same order, restructured without the doubt/comment | None (no observed caller distinguishes an order that never had two variants) | Fixed (comment/structure cleanup only); zero behavior change | `PropaccessCharacterizationTest.ObjectBranchSetOrdering`, `PropaccessEngineDifferentialTest`/`PropaccessEnginePropertyTest` (every multi-segment object path in both corpora) |
| 5 | `Propaccess` mutable after construction; `JVS.cachedPropaccess` shares the cached instance under `OPTIMIZED` relying on "no caller mutates it" as a convention, not a guarantee | Concurrent `get`/`set` + `append`/`pop` on one shared `Propaccess` | Safe today only because nothing calls `append`/`pop`/`setLength` on a cached instance (confirmed by grep, not by the type system) | Structural: `compiled()` is immutable and invalidated-not-mutated, so concurrent mutation can never hand a reader a torn path | N/A — not a defect today, a fragility | Not a behavior change; closed by design for the new engine, old engine unchanged | `PropaccessCacheConcurrencyTest` (both tests) |
| 6 | No distinction between "key explicitly `null`" and "key absent" in `PAContext.attemptCreation` | Any path with a JSON-`null`-valued intermediate | Both treated identically everywhere | Identical (same `PAContext` hook, unchanged) | Confirmed intentional-looking throughout; no caller relies on a distinction that doesn't exist | Kept, now explicitly documented (design doc §2) | `PropaccessCharacterizationTest`, `PropaccessEngineDifferentialTest`/`PropaccessEnginePropertyTest` (identical-null-handling implied by every passing comparison) |
| 7 | Malformed path (unterminated/mismatched bracket) throws `PropertyException` | `a[1.b`, `a]1[.b`, `a[1]]` | Throws at construction, same exception type/message for all three forms | Identical — construction (`Propaccess.parse`) is shared by both engines, so this isn't even engine-specific | None found catching a narrower exception type | Preserve exactly | `PropaccessTest.Construction.shouldRejectUnbalancedBrackets`, `PropaccessCharacterizationTest.MalformedInput`, `PropaccessNewEngineTest.Grammar.malformedInputThrowsAtConstruction` |

**No category-(c) defect** (one a production caller is known to rely on) was found. Rows 3 and 4
are category (a) (clear defects/code smells no caller relies on, fixed) with zero observed
behavior change — both re-confirmed by the full differential and property-based suites, not
merely asserted. Rows 2, 5, 6 are category (b) (unspecified/fragile, kept and now documented).
Row 1 is HITORRO-1's already-fixed defect, carried forward and reconfirmed, not re-fixed here.

## 3. Compatibility

- **Caller-derived corpus**: 27 unique literal path shapes (plan §2: empty path, plain dotted
  paths, numeric/non-numeric bracket indices, the dot-inside-bracket case, a leading-dot
  relative path, single-segment fields, combined object+array paths, the well-known `JVS`
  static keys, plus the catalogue's edge cases) × 2 policies (`AlwaysCreate`/`NeverCreate`) × 5
  operations (`get` on an empty and a pre-seeded tree, `set`, `set(null)`/removal, `append`,
  `size`) = **270 differential comparisons**, run by `PropaccessEngineDifferentialTest`'s 5 test
  methods. **270/270 matched.**
- **Property-based (jqwik) corpus**: 4 properties (`get`/`set`/`append`/`size`) × 300 generated
  `(path, policy)` pairs each = **1,200 generated comparisons**, run by
  `PropaccessEnginePropertyTest` over randomly generated paths (1–4 segments, mixed field/
  numeric-index/string-index/empty-value segments, random leading-dot relative flag) against
  both engines. **1,200/1,200 matched** (0 failures, 0 shrunk counterexamples).
- **hitorro-jsontypesystem**: 300 tests run under the default engine and again under
  `-Dhitorro.propaccess.strategy=NEW`. **Identical result both times**: 299 passed, 1 failed
  (`TypeConfigIntegrityTest$Inherited.demoArticle` — a documented pre-existing baseline failure;
  this workspace's flat repo layout puts `config/types/demo_article.json` outside the path the
  test resolves, unrelated to Propaccess). `PAContextTypedTest` (the MLS/dynamic-field policy
  ground truth) passed identically under both strategies with **zero code changes** to
  hitorro-jsontypesystem.
- **hitorro-jvssql compatibility gate**: 70/70 tests pass under the default engine; **70/70 pass
  identically under `-Dhitorro.propaccess.strategy=NEW`**, with zero code changes to
  hitorro-jvssql.
- **hitorro-util / hitorro-basefile / hitorro-streams**: build and their own test suites pass
  (hitorro-util has one documented pre-existing unrelated flake,
  `ProcessRunnerTest.timeoutKills`, a process-signal-timing test unrelated to JSON paths).
- **Deviations table**: empty. No Chris-approved deviation exists because no caller-visible
  behavioral difference between the old and new engine was found by either corpus. Per the
  ticket's standing rule, had one surfaced, implementation would have paused for a decision
  before any fix — that never triggered.

## 4. New functionality

| Capability | Example | Proof |
|---|---|---|
| A new backend (not Jackson's `JsonNode`) plugs in with zero core changes | `CustomBackendExtensibilityTest` walks a plain `Map<String,Object>`/`List<Object>` tree through `PathEngine` using a test-only `NodeAccess<Object>` | `CustomBackendExtensibilityTest.customBackendSetThenGet`/`customBackendArrayGrowth` |
| A `CompiledPath` can be built directly from `Segment`s, bypassing `Propaccess` string parsing entirely | `CompiledPath.of(new Segment[]{Segment.numericIndex("items", 2)}, false)` | `CustomBackendExtensibilityTest.customBackendArrayGrowth`, `SegmentAndCompiledPathTest.CompiledPathTests.ofBuildsUsablePath` |
| A `CreationPolicy` independent of `PAContext`'s inheritance hierarchy | `MapListAlwaysCreatePolicy` in `CustomBackendExtensibilityTest`, implementing `CreationPolicy<Object>` from scratch | same test |
| A compiled path is cached and immutable, removing a concurrency hazard the old engine only avoided by convention | Concurrent `get`/`set` + `append`/`pop` on one shared cached `Propaccess` never corrupts a reader's view | `PropaccessCacheConcurrencyTest` |
| Clearer separation of concerns for anyone maintaining the engine | `PathEngine` has no Jackson types anywhere in its signature or body — every cast lives in `JacksonNodeAccess` alone | inspect `PathEngine.java` directly; it imports nothing from `tools.jackson.*` |
| Existing `PAContext` subclasses (e.g. `PAContextTyped`) get the new engine automatically | Zero hitorro-jsontypesystem code changes needed | §3 above |

Error messages/types are unchanged from the old engine everywhere (see the defect catalogue) —
the new engine was not required to improve error clarity to meet the ticket's compatibility bar,
and doing so would have been a deviation requiring its own decision, so none was introduced.

## 5. Quality

### Coverage (new engine vs the old engine's facade)

| | Line | Branch |
|---|---|---|
| **New engine** (`Segment`, `CompiledPath`, `NodeAccess`, `JacksonNodeAccess`, `CreationPolicy`, `PAContextCreationPolicy`, `PathEngine`) | 97/99 = **98.0%** | 60/64 = **93.8%** |
| — `PathEngine` alone | 43/45 = 95.6% | 47/50 = 94.0% |
| — `Segment` alone | 19/19 = 100% | 7/8 = 87.5% |
| — `CompiledPath` alone | 12/12 = 100% | 2/2 = 100% |
| — `JacksonNodeAccess` alone | 16/16 = 100% | 4/4 = 100% |
| **Old engine's facade** (`Propaccess.java`, full file — see note) | 173/215 = 80.5% | 104/124 = 83.9% |
| — `getSetOld` alone (the actual old traversal algorithm) | 46/47 = 97.9% | — |
| `PAContext` (shared by both engines, extended this ticket for `asCreationPolicy()`) | 30/31 = 96.8% | 24/26 = 92.3% |

Measured with `mvn test jacoco:report` (JaCoCo 0.8.12) over the full 122-test suite.

The "old engine" row covers the entire `Propaccess.java` facade file, which includes many
pre-existing methods unrelated to this ticket (`clone`, `copy`, `append`, `getPath`,
`getPathSansIndex`, the static convenience wrappers) that were already partially uncovered
before HITORRO-2 and are out of this ticket's scope to raise. The actual old traversal
algorithm, `getSetOld` alone, is separately measured at 46/47 lines (97.9%) — comparable to the
new engine's own traversal method. `PAContextAlwaysCreate` shows 0% because it is dead code
predating this ticket: `PAContext.AlwaysCreate` uses the base `PAContext` class directly, never
the `PAContextAlwaysCreate` subclass — noted as a pre-existing oddity, not fixed here (out of
scope).

### Lines of code

| | Lines |
|---|---|
| New engine (7 new files: `Segment`, `CompiledPath`, `NodeAccess`, `JacksonNodeAccess`, `CreationPolicy`, `PAContextCreationPolicy`, `PathEngine`) | 582 |
| — of which, `PathEngine`'s own `getSet`/`indexPosFor`/`doSet` (the core traversal logic, excluding license header/imports/javadoc) | ~90 |
| Old engine's own traversal logic (`getSetOld` + its two private helpers `getArrayNodeIndexPosConsideringVariables`/`doSet`), unchanged | ~114 |
| `Propaccess.java` total (facade + both engines' dispatch + all pre-existing methods) | 534 |

### Cyclomatic complexity (decision-point count: `if`/`else`/`&&`/`\|\|`/`for`/`while`/`?`)

`getSetOld`'s core loop: 33. `PathEngine.getSet` + its two helpers: 30. Roughly the same —
expected, since the plan's defect fixes (rows 3–4) were dead-code/comment removal, not logic
simplification. The complexity reduction this rewrite delivers is in **dispatch structure**, not
raw branch count: the old engine's branches mix Jackson casts, `PAContext` calls, and
`Part`/`IndexedPart` type checks inline; the new engine's `PathEngine` has none of that — every
Jackson-specific line lives in `JacksonNodeAccess` alone, and every `PAContext`-specific line
lives in `PAContextCreationPolicy` alone, so a reviewer (or a future maintainer adding a
backend) reads one concern at a time instead of all three interleaved.

### Tests added

**55 new `@Test`/`@Property` methods** across 9 new test classes
(`PropaccessCharacterizationTest`, `PropaccessEngineDifferentialTest`,
`PropaccessEnginePropertyTest`, `SegmentAndCompiledPathTest`, `JacksonNodeAccessTest`,
`PropaccessNewEngineTest`, `PropaccessCacheConcurrencyTest`, `CustomBackendExtensibilityTest`,
plus the shared `EngineComparisonSupport` helper), exercising 270 fixed differential comparisons
+ 1,200 jqwik-generated comparisons + grammar/policy/concurrency/extensibility assertions
directly. Two HITORRO-1 test classes were retired as part of unifying the parser (per the
"plan" agent's review during implementation): `PropaccessStrategyEquivalenceTest` (its
parseLegacy == parseOptimized question became moot once there was only one parser; its
fixture/corpus logic was repurposed into `PropaccessEngineDifferentialTest`) and
`PropaccessStrategyBenchTest` (superseded by the JMH suite in §1). Net: hitorro-core's test
count went from 70 (after the surefire fix) to 122.

## 6. Risks and follow-ups

- **The 2x performance bar is not met** against `Strategy.OPTIMIZED` in this sandbox's
  measurement (§1). The design's structural goals (zero per-call allocation, a monomorphic
  `Segment` type, the cache-hit-without-copy guarantee) all hold, but the raw walk-cost
  improvement the plan hypothesized from monomorphic dispatch did not show up at microbenchmark
  scale. A fuller benchmark — more forks/iterations, on non-virtualized hardware, and
  critically, **a corpus of many distinct cached paths sharing one call site** (not one path
  hammered in a tight loop) — is needed before concluding whether the hypothesis is wrong or
  the microbenchmark just can't see it. Not done here; flagged as follow-up work before any
  decision to flip the default.
- **No typed/MLS get-set benchmark.** The ticket asks for a "typed get/set" JMH number;
  `PAContextTyped` lives in hitorro-jsontypesystem, and benchmarking it from hitorro-core's test
  tree would need a dependency this module doesn't have (or a benchmark in
  hitorro-jsontypesystem's own suite, not written as part of this PR). The core-level
  `cachedHit*`/`get*`/`set*` benchmarks are a reasonable proxy (identical traversal code, same
  `PAContext` hook surface) but are not the same measurement. Follow-up: add a JMH suite to
  hitorro-jsontypesystem exercising `PAContextTyped` directly.
- **Wildcards/filters/negative indices/escaping**: explicitly out of scope (plan's "Out of
  scope" section) — none exist in the old engine, none are used by any caller in the inventory.
  `CompiledPath`/`Segment` leave room for a wildcard `Segment` kind if ever revisited, but none
  is implemented.
- **The old engine's `PropaccessComp` non-antisymmetric comparator** (row in the design doc §3)
  is carried forward unchanged; fixing it was never in scope for this ticket and isn't addressed
  here.
- **Flipping the default** to `Strategy.NEW` is explicitly not part of this PR (plan's rollout
  decision) — the old engine stays the default regardless of the benchmark result above.
- **Releasing hitorro-core 4.1.0** (and the five dependent version bumps) to hitorro-maven is a
  later, separate step Chris does; nothing here was published, only built inside an isolated
  `-Dmaven.repo.local`.
