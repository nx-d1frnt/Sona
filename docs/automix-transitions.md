# Musical transitions

`TransitionPlanner` builds a shared preview/playback plan. It uses only cached analysis;
manual skips additionally pass their actual outgoing position. The bounded preview cache
is invalidated when either immutable analysis object changes.

- Vocal Handoff keeps the outgoing track at full level until a detected vocal pause,
  with a quiet instrumental lead from the incoming track. It requires measured low-vocal
  coverage for that lead. It does not isolate stems or identify linguistic phrase boundaries.
- Beat Cut uses a 1–2 second crossfade when both local beat grids have confidence >= 0.45 and at least six beats,
  their tempos differ by more than 6% (including half/double-time comparison) or energy
  changes by at least 0.18, and both entry/exit regions
  have low vocal scores. It uses measured beats rather than extrapolating a track-wide grid.
- Echo Out captures the outgoing audio, fades its dry signal, stops feeding new audio into
  the delay and decays the wet tail. Delay is half or one source beat. It runs at natural
  speed, so Sonic's parameter-drain EOS cannot accidentally synthesize an early echo tail.
  At real EOF the processor emits at most two seconds of tail. The outgoing deck's upcoming
  items are temporarily removed and restored on completion/cancellation, avoiding auto-advance.
- Vinyl Brake / Tape Stop simulates turntable power cut and motor deceleration. When transitioning
  across a severe tempo gap (> 15% BPM delta and energy drop), the outgoing deck decelerates
  smoothly down to 0.25x playback speed while applying a steep 2-pole low-pass filter sweep down
  to 120 Hz, accompanied by a power-cut volume envelope, letting the incoming track drop on Beat 1.
- Downbeat & Phrase Alignment: Detects downbeat phase modulo 4 from spectral novelty peaks,
  identifying Bar 1 Beat 1 and 4-bar (16-beat) / 8-bar (32-beat) phrase boundaries. Cue-in
  and mix-out alignment prioritizes phrase boundaries and downbeats to ensure drops land on
  natural musical measures.
- Smart Vocal Anti-Clash Ducking: When both tracks contain active vocal lines in the crossfade
  region (`outVoice >= 0.28` and `inVoice >= 0.28`), the DSP automatically carves out the
  human vocal presence pocket (800 Hz – 3500 Hz) by up to -11 dB on the outgoing deck while
  fully preserving sub-bass and high-frequency sparkle.
- Level matching uses local mono K-weighted loudness estimates (400 ms blocks, 100 ms hop,
  -70 absolute / -10 LU relative gating), with bounded correction toward -18 and observed
  sample headroom. The stereo-linked sample limiter catches unmeasured playback peaks.
  This is not certified full-track stereo integrated-LUFS or oversampled true-peak metering.

K-weighting/gating design: https://www.itu.int/dms_pubrec/itu-r/rec/bs/R-REC-BS.1770-3-201208-S!!PDF-E.pdf
Filter prototype reference: https://github.com/BrechtDeMan/loudness.py

## Cache and playback cost

The existing `sona_automix_analysis_v7.json` cache is extended with optional loudness sections
and a completion flag. Old entries retain vocals and beats; only local PCM windows are
re-decoded once to add loudness, without invoking YAMNet/beat tracking again. Silence or
failed measurement is marked attempted to prevent repeated decoding every playback.
New entries compute all features from the same decoded windows. Per-track gain survives
EQ/decoder resets, ramps over a finite number of frames, and returns exactly to bypass
when normalization is disabled.

## Validation

Run `./gradlew :app:testDebugUnitTest :app:assembleDebug --offline`.
Tests cover plan/queue consistency, vocal coverage, unknown/manual-position fallback,
beat-cut duration, tempo delay, EOF buffer preservation and tail decay, loudness gating,
gain/headroom, stereo limiter balance and return to bit-perfect bypass.

On-device listening remains necessary: try vocal-to-vocal, large tempo jumps, different
mastering levels, manual Next close to EOF, pause/seek/Next on either side of the deck swap,
headphone disconnect, and changing sample rates between consecutive tracks. Check that
cancelling Echo Out preserves the upcoming queue and that the next track keeps its matched
level after the transition. Source-time beat scheduling is not sample-clock synchronization
between Android AudioTracks.

## Анализ библиотеки из настроек

Кнопка шестерёнки на главном экране открывает настройки автомикса. «Анализировать
библиотеку» обрабатывает все доступные треки независимо от строки поиска,
пропуская готовые записи кэша. Флажок «Пересчитать даже сохранённые треки»
запускает повторное распознавание, не удаляя старые результаты заранее.

Треки обрабатываются последовательно отдельным `LibraryAnalysisService`. Запуск из
настроек поднимает foreground service: `mediaProcessing` на Android 15+, `dataSync`
на Android 10–14. Уведомление показывает прогресс и позволяет остановить задачу.
Activity/ViewModel не владеют работой: выключение экрана, уход на домашний экран и
закрытие окна настроек не отменяют анализ. Частичный wake lock удерживается только
во время ограниченного по времени анализа одного трека, освобождается при ожидании
паузы в воспроизведении, отмене, завершении и уничтожении сервиса.

Результат записывается в кэш перед контрольной точкой. SharedPreferences хранят
режим и ID обработанных треков, чтобы `START_STICKY` мог продолжить задачу после
перезапуска сервисом Android, включая принудительный пересчёт без повторения уже
обработанных треков. Принудительная остановка приложения пользователем не вызывает
автоматического возобновления; следующий запуск использует сохранённый кэш.
Системный тайм-аут фоновой работы корректно останавливает сервис и показывает
сообщение в настройках. Уведомления запрашиваются при первом запуске анализа.

Android service types/timeouts:
https://developer.android.com/develop/background-work/services/fgs/service-types
https://developer.android.com/develop/background-work/services/fgs/timeout

## AUTO selection policy

AUTO uses middle exits only on tracks >= 180 seconds, inside 55–67%, after
90 seconds and at least 25 seconds before the outro. A candidate requires either
a detected structural boundary (confidence >= 0.65, within the following eight
seconds) or an actual beat from a local grid with confidence >= 0.65 and six beats.
Both paths require known low vocal risk over the next second (< 0.25) and three
seconds (< 0.35). Continuous/unknown vocals and vocal-only evidence keep the outro.
Pair-specific cue adjustment and beat snapping must preserve this vocal pause.
Explicit MID mode remains available without these AUTO restrictions. Tempo/energy
differences affect transition technique, rather than forcing cutting or keeping a song.

All incoming entries are limited to the intro: at most 24 seconds or 12% of
duration, whichever is smaller, also leaving 45 seconds before the outro. AUTO
uses the normal intro cue even when exiting the outgoing track in the middle.
Vocal Handoff and beat snapping obey the same bound; cached deep cues cannot bypass it.
Unknown rhythm never enables tempo stretching. Echo without a measured outgoing
beat uses an unquantized 320 ms delay and a three-second envelope.

Style selection accepts moderate rhythm evidence, while tempo stretching still requires
confidence >= 0.65 and residual mismatch <= 1%. Echo Out can bridge a tempo gap > 6%
or simultaneous vocal activity > 0.35 using the outgoing local rhythm. Handoff searches
for a pause up to six seconds away and an instrumental lead across the measured intro,
including regions before the default cue. No random style rotation is used.

The outgoing cue is also evaluated against the incoming three-second vocal entry.
For a vocal entry, the planner searches within six seconds of the normal cue for
less overlap with outgoing vocals, penalizing unnecessary movement. It keeps the
same point when no measured improvement exists. The search stays inside the
selected mid/outro region and leaves room for the overlap. Manual Next preserves
its actual outgoing position. Prepared incoming audio is reused only when its
queue index, song ID and complete transition plan still match.

## Entry-aware playback protection

Automatic middle exits require 45 seconds of actual foreground-deck playback since
entry. In the last 12 seconds, an outro may proceed after five seconds of actual
playback so short or seeked tracks are not blocked. Source seeks, deep cue-in, pauses
and buffering do not satisfy that timer;
manual Next remains immediate. A middle cue less than 45 source seconds after entry
falls back to the outro. Preview/prebuffer/playback plans include the entry position
in their cache key. Incoming intro entries leave at least 45 seconds before the incoming
track's normal outro. `SonaAutomix` logs actual from/to IDs, positions, technique,
heard time and manual/automatic origin for device diagnosis.

Old cache entries with no vocals, beats or loudness receive one full retry, retaining
usable profiles. `featuresVersion` records that retry even if it fails, preventing
repeated battery-intensive retries. The complete analysis deadline is 60 seconds;
individual decode windows retain their own eight-second timeout.

On the Realme device, analysis failed with `Discontinuous PCM timestamps`.
The collector now fills forward decoder gaps up to 50 ms with silence in the analysis
buffer, preserving the source timeline, and skips duplicate priming samples. Larger
gaps remain errors. This affects analysis only; playback audio is untouched.

Device verification: Realme foreground service reported `mediaProcessing` (0x2000).
After Home and display sleep, completed checkpoints increased from 18 to 19;
notification progress subsequently reached 26/1949. The notification Stop action
set the persistent running flag false, removed the checkpoint and stopped the service.
The test task was stopped; it is not left consuming battery after verification.

Listening time uses monotonic time bounded by actual source-position advancement and
playback speed. Sparse progress ticks while the display sleeps count real played audio;
a stalled decoder and seeks do not. Discontinuities reset the position baseline.

During preparation/fade, outgoing upcoming items are temporarily detached for every
technique, then restored on completion/cancellation. The outgoing item may reach real
EOF while incoming prepares; it is never preemptively paused near EOF. Preparation
failure restores the queue and resumes playback; a terminal active deck advances the
canonical queue. Player decode errors are logged and can advance to the following item.
This fallback does not pretend a DJ transition succeeded.

Device regression check on Realme: after seeking near the first track's outro,
`SonaAutomix` recorded an automatic transition at source 173643 ms with 12614 ms
actually heard. MediaSession then reported PLAYING on queue item 1 without error.
Seeking that item to EOF continued to queue item 2, also PLAYING without error.
Test playback was paused afterwards. Preparation timeout/error recovery remains
covered by code-path inspection; no forced codec failure was injected on-device.

## Manual scrubbing and analysis cost

A user seek bypasses the listening minimum for the current item; discontinuities from
buffering and automatic deck changes do not. The exemption resets at the next item.
The existing 2.5-second settling interval after a manual seek remains. The UI uses
the same exemption when presenting the mix point.

Realme measurements before decoder polling adjustment: typical decode 5.5–8 s,
beat tracking 1.2–1.4 s, vocal inference 1.0–1.3 s, cache save 0.14–0.17 s per track;
some files also hit an eight-second window deadline. The input queue is now polled
without blocking before draining output, whose wait is 1 ms. The same PCM windows,
beat algorithm and vocal classifier are retained. YAMNet is reused under the decoder
semaphore and released when the library task finishes, stops, or fails. Timing logs
use `SonaAnalysisPerf` so decoder bottlenecks can be distinguished from inference.

## Bounded parallel analysis

A rendezvous-channel pipeline now runs one sequential decoder worker and one
sequential feature worker on Dispatchers.Default. While beats/vocals are computed
for a window, the decoder can prepare the following window. Lookahead cannot exceed
one prepared window. Output ordering, analyzed windows and feature algorithms remain
the same. YAMNet is accessed by one consumer under the existing per-engine analysis
permit. Cancellation or stage failure cancels both stages and releases codec resources.
Tests verify overlap, bounded preparation, ordering and error propagation.
`SonaAnalysisPerf` reports wall time as well as accumulated per-stage timings; overlapped
stage timings must not be added together as total duration.

### Pipeline & Codec Performance Upgrades:
- **Decoder session reuse**: `AudioWindowDecoder.decodeWindows` opens `MediaExtractor` and `MediaCodec` once per track, using `seekTo` and `decoder.flush()` between the 3 chronological windows (intro, mid, outro) instead of 3 complete creation/teardown cycles per file.
- **YAMNet JNI zero-copy**: `YamnetVocalDetector` copies PCM windows directly using `FloatBuffer.put()` native memcpy rather than a 15,600-iteration Kotlin loop. Pre-allocates static AudioSet class indices and uses dynamic CPU core allocation (`setNumThreads`).
- **Concurrent Loudness evaluation**: ITU-R BS.1770 K-weighting runs inside the window consumer stage in parallel with subsequent window decoding.
- **BeatTracker precomputed Hann window**: Eliminates repeated trigonometric calculation in spectral flux passes.
- **SQLite WAL**: Enabled Write-Ahead Logging (`enableWriteAheadLogging`) in `AnalysisDatabaseHelper` and `UserLibraryDatabaseHelper` for non-blocking concurrent commits.

Initial Realme pipeline samples (different songs, not a controlled A/B benchmark):
wall times 4977, 7003 and 6298 ms, plus cache saves of 226, 174 and 170 ms.
Their summed decode/beat/vocal times were 6276, 8514 and 7582 ms respectively,
confirming stage overlap on-device. These samples do not establish a fixed speedup
for all formats or for files that hit decoder timeouts. Existing library work was
resumed and left running with the display off after verification.

## Smart shuffle chain and transition quality

SMART builds a greedy chain through the entire upcoming queue using cached analysis,
then continues analyzing a stable snapshot of the remaining tracks. It no longer
stops after matching the current track. Each link inspects up to 25 candidates and
combines track compatibility (40%) with confidence-adjusted plan quality (60%), with
the existing artist-repeat penalty and deterministic selection among near ties.
Past/current tracks stay in place; manually locked adjacencies move together as blocks.
Planning runs on Default, supports cancellation, and discards results when playback,
mode, entry position, locks or queue change while it is running. Unanalyzed tracks
remain in the queue, and newly analyzed tracks progressively improve the chain.

Every computed TransitionPlan carries a heuristic quality prediction and confidence
(0–100). Quality measures residual local tempo mismatch after the actual speed
ratios (including half/double time), vocal collisions sampled across the planned
cue windows and gain envelope, energy/key compatibility, and available overlap
before EOF. Echo and short beat cuts tolerate larger tempo gaps. Unknown vocals
use a conservative prior rather than silence; local rhythm/vocal/key coverage
controls confidence. These are uncalibrated predictions, not measured listening
ratings or guarantees. Match remains the separate whole-pair compatibility score;
its former artificial 60–62% minimum has been removed.

Queue connectors show predicted transition quality plus confidence. A manual Next
stores quality from the actual outgoing position and shortened plan, alongside its
actual cue, tool and duration. Automatic previews account for the current entry
position. Tests cover local vocal conflicts, insufficient overlap, missing evidence,
plan/metadata equality, ranking, multiple queue links, partial analysis and locked blocks.

## Large-library smart shuffle responsiveness

The previous implementation waited for the whole cached queue (up to 25 complete
transition plans per link) before publishing any reorder, then repeated that full
pass after every decoded track. SMART now publishes the nearest link first, then
continues in batches of eight, yielding between batches. Compatibility and artist
penalties shortlist six of the 25 candidates before expensive cue/quality planning.
Newly analyzed tracks replan the nearest eight links and at most 33 links around
the affected candidate window, instead of restarting the entire library.

Batch metadata is built on Default alongside the queue order and published with
it. Actual media-item moves, including locked blocks, are applied to ExoPlayer;
its entire upcoming playlist is no longer recreated after each smart match.
Generic preview rebuilding prioritizes 32 nearby links in SMART mode; the batch
worker fills distant links as it progresses. Obsolete unplayed transition previews
are removed, and stale background previews cannot overwrite a changed adjacency.
`SonaSmartQueue` logs queue size, batch start/link count, wall time and move count.

Regression tests cover bounded first-batch analysis lookups for 10,000 tracks,
progressive versus single-pass chain equality, media move parity with locked blocks,
and cancellation before traversing a large tail. Synthetic JVM timings do not
represent decoding time or on-device performance.

Completed smart links also retain their immutable analysis identities, automix mode,
entry position and planned next cue. An automatic deck change can reuse these links
and continue into the previously unprocessed tail. A changed analysis, neighbour,
mode or entry invalidates reuse; user queue edits/shuffle changes clear it. Local
replanning after new analysis bypasses reuse for the affected windows. Regression
coverage includes resuming a 2,000-track chain after a deck change and invalidation
of stale inputs, including a valid zero cue.

Realme RMX3491 check with 1,979 queue items: the first published smart link took
189 ms; subsequent batches of eight typically took about 0.7–1.7 seconds in the
observed log. Queue connectors displayed multiple planned transitions and the
player remained responsive while the tail continued. These are observed samples,
not a fixed latency guarantee or a benchmark for uncached audio decoding.

## UI load and queue notice lifetime

Queue updates now replace one minimal changed ExoPlayer segment per batch instead
of issuing up to eight timeline moves. MediaItems and adjacency keys are built on
Default. The same analysis snapshot and immutable ordered list are reused for UI
publication. Tail work runs at background thread priority with a 150 ms yield.
The incoming deck is invalidated only when its next song changes; tail-only edits
update its future segment while preserving the buffered song.

Foreground trigger polling holds a separate plan keyed by immutable analyses,
mode and entry, computed on Default. Bulk planning cannot evict this foreground
plan and force cue/quality searches on the playback/UI thread. NowPlaying also
computes its preview on Default and resolves only the two relevant analyses.
The queue sheet uses a single lazy items interval for alternating tracks and
connectors, rather than rebuilding thousands of item declarations on every frame.

The queue-updated notice is emitted once for the nearest-track change during a
song/shuffle session. The UI latches that first event and expires it after six
seconds; subsequent tail batches cannot extend or replay it. Tests simulate 30
seconds of continuous events and cover expiration/reopening and session reset.
A 2,000-item timeline regression checks that replacement trims unchanged edges
and leaves the buffered next item outside a tail-only replacement.

Progress interpolation now exposes State<Float> without reading it in NowPlaying:
only the wave slider reads it in composition, and MiniPlayer reads it in Canvas.
This prevents every interpolated progress frame from recomposing the fullscreen
artwork/blur/queue subtree. A Realme UI check captured the queue-updated notice
at playback 0:30 and no notice at 0:46 while SonaSmartQueue continued publishing
batches for the 1,979-track queue. Unit tests and debug assembly passed (131 tests).


## Preference-aware planning and session variety

Playback observes the persisted automix settings directly. Preferred transition duration
(4–16 seconds), harmonic compatibility, vocal-clash avoidance and energy matching flow
through immutable `AutomixPreferences` to live plans, smart queue ranking, generated-set
compatibility and Now Playing previews. Duration participates in cue bounds. Short beat
cuts, echo tails, tape stops and safer fallback fades retain technique-specific durations.
Disabling vocal avoidance removes vocal-driven handoffs, echo selection, cue penalties and
presence ducking; AUTO's conservative vocal-pause requirement for middle exits remains.
Disabling harmonic or energy matching removes that factor from compatibility and plan
selection. Displayed quality remains the full acoustic heuristic, independent of preference
weights, so disabling a rule does not hide an audible conflict.

Preference changes invalidate upcoming planning/prebuffer inputs and completed smart-link
reuse. Results computed with old preferences are discarded. An active overlap finishes
with its original plan before the newest preferences apply; completed transition history
is retained.

The planner compares at most five variants: its musical-rule baseline, a short natural-speed
isolator fade, a shorter baseline where allowed, and up to two nearby measured intro cues.
An alternative must improve confidence-adjusted selection utility by more than six points.
Vocal handoffs retain their protected lead. Outgoing AUTO/manual positions never move in
this comparison; incoming intro bounds and local tempo-sync requirements remain in force.
Vocal ducking is recomputed for each candidate's actual cue and overlap. Missing local
rhythm defaults to the isolator rather than an unsupported beat-dependent effect. Tape
stops, like echo and short cuts, are scored as bridges rather than sustained tempo locks.

A new queue or newly enabled SMART session gets a new random seed and a frozen snapshot
of up to 200 tracks played in the last 24 hours, read off the main thread from existing play
statistics. The seed is stable across progressive batches, analysis updates and deck changes.
Recently played candidates get a soft penalty, and matching artist/title metadata (ignoring
parenthesized/bracketed version labels) gets an additional penalty within eight queue
positions. These are preferences rather than exclusions: every queue item remains, unknown
metadata stays eligible, and manual adjacency locks still win. Version matching is a metadata
heuristic, not audio fingerprinting. No new history database or schema migration is needed.

Validation: `./gradlew :app:testDebugUnitTest :app:assembleDebug --offline` passes, including
regressions for settings mapping/cache separation, 4/16-second plans, disabled scoring
rules, vocal ducking, a safer manual fade near EOF, unknown local rhythm, session stability,
new-session variety, recent-play cooldowns, alternate versions and batch/lock consistency.
These JVM checks do not establish audible quality or device timing; on-device listening
remains necessary.
