# ADR-0006: Minecraft UI and Input

- Status: Accepted / P0 (API and client launch verified; interactive IME checks remain manual)
- Date: 2026-12-07
- Related roadmap: P0, P2, P4
- Related ADRs: 0002, 0005, 0009

## Context

Minecraft 26.1's UI rendering entrypoint differs from older immediate-mode rendering practices. The
26.1 documentation example uses `GuiGraphicsExtractor`, and Widgets override
`extractWidgetRenderState(...)`. Vanilla Minecraft has also changed IME candidate-display behavior.

DataBench is a multiline IDE editor. It cannot assume that the single-line `EditBox` covers
scrolling, line numbers, selection, completion positioning, and semantic highlighting. However,
fully custom rendering also means focus, IME, clipboard, and keyboard-event behavior must be
verified.

## Decision

- Use a dedicated Minecraft Screen and Widget for the MVP.
- Base rendering on the `GuiGraphicsExtractor` and corresponding render-state API in 26.1.2.
- Do not use Swing or JCEF.
- Do not use Mixin by default.
- Keep input, IME, clipboard, rendering, and document model in separate layers.
- IME preedit is temporary display state and does not directly modify the document; only commit
  creates a TextEdit.
- Insert user input by code point; document ranges remain UTF-16.
- Caret, selection, mouse coordinates, font advances, and scroll offsets use one consistent layout
  calculation.
- Lay out only visible lines and a small overscan region.

## Alternatives

### A. Embed Swing/JCEF

Rejected. Minecraft's UI lifecycle, coordinate system, and rendering state differ from desktop UI;
introducing a separate window/rendering system adds focus, scaling, and input problems.

### B. Extend EditBox and Embed the Vanilla MultilineTextField

Fallback spike option. Advantages: reuses the vanilla input path. Disadvantages: the vanilla
control's positioning, scrolling, and multiline completion layout may not meet IDE requirements and
may require Mixin.

### C. Dedicated Screen + Widget (Selected)

Provides full layout control and can decouple the document model from Minecraft APIs, but IME and
clipboard feasibility must be proven in P0.

## P0 Verification

The 26.1.2 API surface was verified from the resolved Minecraft artifact and wired into the P0 probe
screen:

- `Screen.extractRenderState(GuiGraphicsExtractor, int, int, float)` is the rendering entrypoint;
  `Screen.extractRenderStateWithTooltipAndSubtitles` is final and calls the background, then the
  screen state.
- `AbstractWidget.extractWidgetRenderState(GuiGraphicsExtractor, int, int, float)` is the custom
  widget hook. The probe implements it directly.
- `GuiGraphicsExtractor` provides `fill`, `fillGradient`, `text`, `centeredText`, scissoring, and
  the `pose()` matrix stack.
- Input uses `KeyEvent(input, key, scancode, modifiers)`, `CharacterEvent(codepoint)`, and
  `PreeditEvent(fullText, caretPosition, blocks, focusedBlock)`. The probe subclasses `EditBox` to
  log `charTyped` and `preeditUpdated` while retaining vanilla editing behavior.
- Clipboard access is `Minecraft.getInstance().keyboardHandler.getClipboard()` and
  `setClipboard(String)`.
- `KeyMapping` uses the `(String, InputConstants.Type, int, KeyMapping.Category)` constructor;
  `KeyMapping.Category.MISC` is used for both keys.

The following remain interactive checks because they depend on the desktop input method and window
manager:

- Screen/Widget renders on both Fabric and NeoForge 26.1.2.
- Keyboard focus and IME candidate behavior are correct.
- The lifecycle of Chinese input preedit/commit is clear.
- Clipboard read/write does not depend on private `EditBox` state.
- Input remains correct after Alt-Tab, fullscreen changes, and GUI-scale changes.

The P1 screen is deliberately empty except for its title, hint, and Close button, so the first
interactive check does not depend on a complex editor layout.

If the standalone Widget cannot handle IME reliably, first evaluate a hybrid approach using vanilla
input controls with a custom text view. Allow Mixin only when there is evidence that the API truly
cannot meet the requirement and the spike supports it; create a new ADR to record its scope and
compatibility cost.

## Consequences

- The editor must implement its own layout, scrolling, selection, and caret.
- The input layer must cover IME/clipboard boundaries that vanilla controls may already handle.
- Minecraft 26.1.2 is the only target version; UI API upgrades must be validated separately.
- `EditBox` is a useful fallback for IME behavior, but its single-line layout is not the editor
  design. The probe proves the input event path before the custom editor widget is built.
