# Changelog

Versions follow this rule: a bug or security fix increments `0.0.X`, and new functionality
or new platform support increments `0.X.0`.

## [0.3.2] - 2027-01-02

### Fixed

- The Brainfuck optimizer dropped cells whose changes cancel out in a loop, such as `[-<+->]`. A program that
  ran off the tape there ended normally when optimized, instead of failing like the unoptimized one.
- `VmOptimizer` turned `push -32768; neg` into `push 32768`, which takes a byte more. In a program close to
  64 KiB the code grew until jumps no longer reached their targets, and a valid program failed with an
  `IllegalStateException`. No rewrite makes the code longer now.

## [0.3.1] - 2026-12-24

### Security

- `Verifier.verify` kept the caller's array, and `VerifiedProgram.code` handed it out. Changing it after
  verification made unverified bytecode run. The verifier now keeps its own copy, and `code` returns
  a copy.

### Fixed

- `VmOptimizer` failed with an `IllegalStateException` on a valid program that used all 1024 stack slots
  around `store k; load k`.
- `pyrite bf` ran forever when its output was closed, as in `pyrite bf endless.b | head`, and showed
  prompts only after the program had ended.
- `pyrite --help` exited with status 2, and a tape too large for memory ended in a stack trace.
- The assembler accepted labels with spaces, such as `push 1: halt`, and silently dropped the
  instruction in them.

### Tests

- Tests only: `VerifierFuzzTest` overwrites 1-4 bytes of 6000 valid random programs and requires
  every mutant the verifier accepts to give the same result or trap on the interpreter, the JIT and
  both after optimization, with no other exception. Before it was added, 600,000 such mutants
  (about 110,000 accepted) and 320,000 random Brainfuck programs on small tapes were run against
  all backends with no mismatch, so no library change.

## [0.3.0] - 2026-11-26

- Added `CfgExporter` and CLI command `pyrite cfg <file> [--optimize] [--format dot|mermaid] [--json]`
  to extract verified basic blocks (with entry stack depths, owning functions, branch/fallthrough/call
  edges) and export deterministic Graphviz DOT, Mermaid flowcharts, or structured JSON.
- Extended `VmOptimizer` with `push k; dup; <op>` folding, strength reduction (`push -1; mul -> neg`),
  idempotent bit-op elimination (`dup; and` and `dup; or`), and `store k; load k -> dup; store k`
  local forwarding, all verified and differentially checked against interpreter and JIT.
- Upgraded Gradle wrapper to `9.9.2`, `actions/setup-java` to `6.3.0`, added Korean documentation
  (`README.ko.md`), and enabled automatic `main` push and pull-request CI triggers.

## [0.2.1] - 2026-11-21

- The CLI and disassembler tests compare output with normalized line endings, so they pass on
  Windows, where `println` writes CRLF. No change to the library or the CLI.

## [0.2.0] - 2026-11-20

- Functions in the stack VM: `call`, `enter` and `ret`. The verifier proves each function
  separately, checks its argument count at every call site, gives every instruction exactly one
  owning function, and requires `ret` to leave exactly one value. The interpreter keeps frames in
  reusable arrays, and the JIT compiles each function into its own static JVM method.
- A call depth limit of 512 on both backends, which traps with `CALL_DEPTH_EXCEEDED`.
- `VmOptimizer`, which removes unreachable code and uncalled functions, folds constants and
  branches on constants, removes identities and cancelling pairs, and threads jumps. Its output is
  verified again after each round, and is a fixed point.
- `Disassembler`, which prints verified bytecode as labelled assembler text annotated with offsets
  and proven stack depths, and reassembles to the same bytes when nothing is unreachable.
- The verifier's analysis is public: `stackDepthAt`, `isReachable`, `ownerOf`, `functions`,
  `instructionCount` and `reachableInstructionCount`.
- New commands `verify`, `disasm` and `bench`, the options `--optimize` and `--json` for `vm`, and
  `--version`. `bench` checks that the interpreter and the JIT agree.
- The command line rejects unknown options and malformed numbers with exit status 2. `vm --jit`
  with `--fuel` is now an error, since the JIT does not meter fuel.
- Differential tests for calls and for the optimizer on random programs, round-trip tests for the
  disassembler, and in-process tests of the command line.

## 0.1.0

First release.

- A stack bytecode VM with a verifier, an assembler and a zero-allocation interpreter.
- A JIT that translates verified VM bytecode directly to JVM bytecode.
- A Brainfuck compiler with a peephole optimizer, a threaded interpreter and a JVM JIT.
- Automatic splitting of large programs around the JVM's method size limits.
- Optional fuel metering, so that infinite loops in untrusted programs can be stopped.
