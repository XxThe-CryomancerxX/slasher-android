# Slasher Video Player v2.0 - Compose Migration with Art Direction

## Intent & Why

The current video player (PlayerActivity + PlayerUi) is a well-engineered but visually dated custom View implementation using programmatic drawing (Canvas, custom IconButton paths, hardcoded colors). It works but lacks:
- Modern Material 3 theming and dynamic color (Material You)
- Proper motion design and micro-interactions
- Art-directed visuals from open archives (Wikimedia, Openverse, Met)
- Accessibility-first touch targets, contrast, content descriptions
- Declarative UI benefits (state-driven, easier maintenance)

**Goal**: Migrate the video player screen to Jetpack Compose with Material 3, applying design-taste-frontend principles for art direction, real photography integration, and browser-validated visual quality.

## Goals

- [ ] Migrate PlayerUi to Compose (PlayerScreen composable)
- [ ] Implement Material 3 theming with dynamic color support
- [ ] Integrate design-taste-frontend artwork sourcing for empty/error/loading states
- [ ] Add fluid motion: shared element transitions, spring animations, staggered reveal
- [ ] Achieve WCAG AA contrast, 48dp touch targets, full content descriptions
- [ ] Support RTL, foldables, adaptive layouts (phone/tablet/TV)
- [ ] Browser-validate key screens at 3 breakpoints
- [ ] Maintain feature parity with current PlayerUi (all gestures, PiP, quality, subtitles, queue, speed, etc.)

## Non-Goals

- Full app rewrite to Compose (only PlayerActivity/PlayerUi)
- Backend/media engine changes (PlaybackEngine, PlaybackService unchanged)
- New media sources or DRM support
- Multi-window desktop mode (beyond standard PiP)

## Anti-Goals (What Would Make This Fail)

- Shipping with hardcoded colors instead of Material 3 color schemes
- Missing accessibility (TalkBack, switch access, large text)
- Janky animations (< 60fps on mid-range devices)
- Visual regression vs current player (controls harder to find, worse contrast)
- Breaking existing queue/audio handoff logic

## Constraints

- minSdk 26, targetSdk 36, compileSdk 36
- Java 17, Kotlin (add to project)
- Existing PlaybackEngine.Listener contract must be satisfied
- PlayerActivity remains the host (View + Compose interop via ComposeView)
- Gradle build must remain fast (< 2 min clean build)
- APK size increase < 2MB for Compose dependencies

## Approaches Considered

| Approach | Description | Trade-offs | Decision |
|----------|-------------|------------|----------|
| **1. Material 3 Views** | Rewrite PlayerUi using Material 3 View components (MaterialButton, Slider, etc.) | Lower migration risk, but Views are legacy; no declarative state; limited motion APIs | ❌ Rejected |
| **2. Enhanced Custom Views** | Keep programmatic Canvas drawing, add design tokens, real artwork | Maximum control, but high maintenance; no platform accessibility/RTL; custom animation code | ❌ Rejected |
| **3. Hybrid Compose Migration** | ComposeView in PlayerActivity, migrate PlayerUi screen by screen | Modern, declarative, best motion/accessibility; interop complexity; learning curve | ✅ **Chosen** |

**Why Approach 3**: The design-taste-frontend skill emphasizes art direction, real photography, and browser validation - Compose's tooling (Preview, Live Edit, screenshot testing) directly enables this workflow. Material 3 Compose components provide the design system foundation. The hybrid approach lets us validate incrementally.

## How It Gets Built (Decided)

### Architecture

```
PlayerActivity (View)
  └─ ComposeView (PlayerScreen)
       ├─ PlayerTheme (Material 3 + dynamic color)
       ├─ VideoLayer (SurfaceView via AndroidView)
       ├─ ControlsOverlay (Compose)
       │    ├─ TopAppBar (title, artwork, close, share, more)
       │    ├─ CenterPlayButton (when paused/buffering)
       │    ├─ BottomControls (seek, transport, quality, speed, subtitle, PiP, fullscreen)
       │    └─ GestureLayer (swipe seek, volume, brightness)
       ├─ ErrorState (art-directed illustration + retry)
       ├─ LoadingState (skeleton + artwork)
       ├─ EmptyState (curated photography)
       └─ OverlayMenus (quality, subtitle, speed, sleep timer, queue)
```

### Key Technical Decisions

| Decision | Rationale |
|----------|-----------|
| **ComposeView in existing PlayerActivity** | Preserves lifecycle, PlaybackEngine binding, PiP, service integration |
| **AndroidView for SurfaceView** | ExoPlayer requires SurfaceView; Compose VideoView not stable yet |
| **Material 3 Compose (androidx.compose.material3)** | Official design system, dynamic color, motion tokens |
| **Accompanist Permissions/Insets** | System bars, PiP insets, edge-to-edge |
| **Coil for artwork loading** | Async image loading, placeholder/error states, memory efficient |
| **design-taste-frontend artwork source** | Wikimedia/Openverse/Met APIs for curated photography |
| **Screenshot testing (Roborazzi/Paparazzi)** | Browser validation step from design-taste-frontend |

### Design Tokens (from design-taste-frontend)

- **Color**: Material 3 ColorScheme (light/dark + dynamic), semantic tokens for media UI (scrim, overlay, accent)
- **Typography**: Inter font (already in assets), Material 3 type scale (Display, Headline, Title, Body, Label)
- **Spacing**: 4dp base unit, 8dp/12dp/16dp/24dp/32dp scale
- **Shape**: Corner radii 0/4/8/12/16/28dp (full)
- **Motion**: Spring specs (stiffness/damping), standard durations (short 150ms, medium 300ms, long 500ms)
- **Elevation**: Level 0-5 (surface, overlay, modal, popover, toast)

### Art Direction Strategy (design-taste-frontend)

| State | Visual Treatment | Source |
|-------|-----------------|--------|
| **Empty queue** | Full-bleed photograph + "No media" copy | Wikimedia "Cinema" category |
| **Loading/buffering** | Skeleton shimmer + blurred artwork thumbnail | Generated from current item artwork |
| **Error** | Illustrative photography + human message | Openverse "broken film" / "glitch" search |
| **Audio mode** | Hero artwork + ambient backdrop blur | Current artwork + backdrop filter |
| **PiP enter/exit** | Shared element transition (artwork → PiP) | Compose shared transition API |

**Image sourcing**: Runtime fetch from Wikimedia/Openverse APIs (cached), fallback to bundled curated set (10 images, ~500KB). No user-facing network requests for artwork - all pre-fetched/cached.

### Accessibility Requirements

- All interactive elements: contentDescription, role, stateDescription
- Touch targets: minimum 48×48dp (Material 3 default)
- Contrast: WCAG AA (4.5:1 text, 3:1 UI) on all color schemes
- Focus order: logical top-to-bottom, left-to-right
- TalkBack: custom actions for seek, speed, quality
- Large text: up to 200% scaling without truncation
- RTL: mirrored layouts, RTL-aware icons

### Adaptive Layouts

| Breakpoint | Layout Changes |
|------------|----------------|
| **Compact (< 600dp)** | Bottom sheet controls, stacked transport, overflow menu for quality/speed |
| **Medium (600-840dp)** | Side-by-side transport + tools, persistent quality button |
| **Expanded (> 840dp)** | Two-pane: video left, controls right; persistent all controls |
| **TV/Leanback** | D-pad navigation, focus highlight, no gestures |

## What's Left to the Builder

### Implementation Phases

1. **Setup** - Add Compose BOM, Material 3, Coil, Accompanist dependencies; configure Kotlin
2. **Theme** - PlayerTheme, ColorScheme, Typography, Shapes, Motion tokens
3. **VideoLayer** - AndroidView wrapper for SurfaceView + ExoPlayer binding
4. **ControlsOverlay** - Compose UI for all control states (collapsed/expanded/hidden)
5. **GestureLayer** - PointerInput for seek/volume/brightness swipes
6. **OverlayMenus** - Quality, Subtitle, Speed, SleepTimer, Queue dialogs
7. **States** - Loading, Error, Empty with art-directed visuals
8. **Artwork Integration** - Coil + design-taste-frontend source abstraction
9. **Transitions** - Shared element (artwork), PiP enter/exit, controls fade
10. **Accessibility** - Content descriptions, custom actions, focus management
11. **Testing** - Screenshot tests at 3 breakpoints, unit tests for ViewModel logic
12. **Browser Validation** - Deploy preview to artifact, validate in browser per design-taste-frontend
13. **Polish** - Haptics, micro-interactions, performance profiling

### Key Files to Create/Modify

```
app/
├── build.gradle.kts (add Compose, Kotlin)
├── src/main/java/com/slasher/app/
│   ├── player/
│   │   ├── PlayerScreen.kt           # Main composable
│   │   ├── PlayerViewModel.kt        # State holder (hoisted from PlayerActivity)
│   │   ├── theme/
│   │   │   ├── PlayerTheme.kt
│   │   │   ├── Color.kt
│   │   │   ├── Type.kt
│   │   │   ├── Shape.kt
│   │   │   └── Motion.kt
│   │   ├── components/
│   │   │   ├── VideoLayer.kt
│   │   │   ├── ControlsOverlay.kt
│   │   │   ├── GestureLayer.kt
│   │   │   ├── TopAppBar.kt
│   │   │   ├── BottomControls.kt
│   │   │   ├── CenterPlayButton.kt
│   │   │   ├── QualityMenu.kt
│   │   │   ├── SubtitleMenu.kt
│   │   │   ├── SpeedMenu.kt
│   │   │   ├── QueueDialog.kt
│   │   │   ├── SleepTimerDialog.kt
│   │   │   └── ArtworkImage.kt
│   │   ├── state/
│   │   │   ├── PlayerUiState.kt
│   │   │   └── ArtworkState.kt
│   │   └── artwork/
│   │       ├── ArtworkRepository.kt
│   │       └── DesignTasteSource.kt  # design-taste-frontend integration
│   └── PlayerActivity.java           # Host ComposeView, delegate to ViewModel
├── src/main/res/values/themes.xml    # Material 3 theme bridge
└── src/androidTest/...               # Screenshot tests
```

### Builder Decisions (My Calls)

- **Kotlin version**: 2.0.0 (Compose Compiler K2)
- **Compose BOM**: 2025.10.00
- **Coil**: 3.2.0
- **Accompanist**: 0.32.0
- **Screenshot testing**: Paparazzi (faster, no device needed)
- **Artwork cache**: Room database (existing) + memory cache (Coil)
- **State management**: ViewModel + StateFlow (not Compose state hoisted to Activity)

### Human Partner Decisions Needed

1. **Artwork source priority**: Wikimedia only, or include Openverse/Met? (API keys needed?)
2. **Bundled fallback artwork**: Provide 10 curated images now, or fetch all at runtime?
3. **Dynamic color**: Full Material You (wallpaper-based) or fixed brand seed color?
4. **PiP transition**: Shared element (complex) or simple cross-fade (simpler)?
5. **Minimum Compose version**: Target Compose 1.7+ (requires Kotlin 2.0) or 1.6.x?

---

## Approval

**Human partner**: Please review and approve this design doc. Once approved, I'll invoke `superpowers:writing-plans` to create the implementation plan with detailed tasks.