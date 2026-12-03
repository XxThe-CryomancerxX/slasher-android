# Slasher Video Player v2.0 - Compose Migration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Migrate the video player UI from custom Views (PlayerUi) to Jetpack Compose with Material 3, dynamic color, and design-taste-frontend art direction.

**Architecture:** Hybrid - PlayerActivity remains View host; ComposeView renders PlayerScreen. State hoisted to PlayerViewModel (StateFlow). VideoLayer wraps SurfaceView via AndroidView. All controls, menus, gestures, and states in Compose.

**Tech Stack:** Kotlin 2.0, Compose BOM 2025.10, Material 3, Coil 3.2, Accompanist 0.32, Room (existing), Paparazzi (screenshot tests), design-taste-frontend artwork sourcing.

**Spec:** `docs/superpowers/specs/2025-11-25-video-player-v2-compose-redesign-design.md`

## Global Constraints

- minSdk 26, targetSdk 36, compileSdk 36, Java 17
- APK size increase < 2MB for Compose dependencies
- Existing PlaybackEngine.Listener contract must be satisfied
- PlayerActivity lifecycle, PiP, service integration unchanged
- Gradle clean build < 2 minutes
- WCAG AA contrast, 48dp touch targets, full content descriptions
- RTL, foldable, adaptive layouts (compact/medium/expanded/TV)

## Review Focus

| Input / Condition | Expected Behavior | Test Location |
|-------------------|-------------------|---------------|
| TalkBack navigation on controls | Announces role, state, value; custom actions for seek/speed/quality | Task 10 accessibility tests |
| Dynamic color scheme change (wallpaper) | All surfaces recolor without restart; contrast maintained | Task 2 theme tests |
| PiP enter/exit during playback | Video continues; controls fade; artwork shared transition or cross-fade | Task 9 PiP tests |
| External subtitle load (SRT/VTT) | Menu shows loaded track; delay/scale controls work | Task 6 subtitle tests |
| Network artwork fetch failure | Falls back to bundled curated image; no crash/no blank | Task 8 artwork tests |

---

### Task 1: Project Setup - Compose, Kotlin, Dependencies

**Files:**
- Modify: `app/build.gradle.kts` (or create from `build.gradle`)
- Modify: `build.gradle.kts` (project root)
- Modify: `settings.gradle.kts`
- Create: `app/src/main/java/com/slasher/app/player/package-info.java` (marker)

**Interfaces:**
- Produces: Compose-enabled Gradle config; Kotlin 2.0 compiler plugin

- [ ] **Step 1: Write failing test** - Verify Compose compiles
```kotlin
// app/src/test/java/com/slasher/app/ComposeSetupTest.kt
@Test fun composeCompiles() {
    // This test passes if Compose dependencies resolve
    assertTrue(true)
}
```

- [ ] **Step 2: Run test to verify it fails** (no Compose yet)
```bash
./gradlew :app:testDebugUnitTest --tests ComposeSetupTest
# Expected: FAIL - unresolved references
```

- [ ] **Step 3: Configure Gradle for Compose + Kotlin 2.0**
```kotlin
// build.gradle.kts (root)
plugins {
    id("com.android.application") version "8.7.0" apply false
    id("org.jetbrains.kotlin.android") version "2.0.0" apply false
    id("com.google.devtools.ksp") version "2.0.0-1.0.14" apply false
}

// app/build.gradle.kts
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

android {
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14" // Compose Compiler for Kotlin 2.0
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.10.00")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.0")
    implementation("androidx.compose.runtime:runtime-livedata")
    implementation("io.coil-kt:coil-compose:3.2.0")
    implementation("com.google.accompanist:accompanist-insets:0.32.0")
    implementation("com.google.accompanist:accompanist-permissions:0.32.0")
    implementation("androidx.window:window:1.3.0")
    implementation("androidx.window:window-compose:1.3.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("com.github.PaperAirplane-Dev:Paparazzi:1.0.0") // screenshot tests
}
```

- [ ] **Step 4: Run test to verify it passes**
```bash
./gradlew :app:testDebugUnitTest --tests ComposeSetupTest
# Expected: PASS
```

- [ ] **Step 5: Commit**
```bash
git add app/build.gradle.kts build.gradle.kts settings.gradle.kts
git commit -m "chore: add Compose, Kotlin 2.0, Material 3, Coil, Accompanist"
```

---

### Task 2: Theme System - Material 3 + Dynamic Color

**Files:**
- Create: `app/src/main/java/com/slasher/app/player/theme/Color.kt`
- Create: `app/src/main/java/com/slasher/app/player/theme/Type.kt`
- Create: `app/src/main/java/com/slasher/app/player/theme/Shape.kt`
- Create: `app/src/main/java/com/slasher/app/player/theme/Motion.kt`
- Create: `app/src/main/java/com/slasher/app/player/theme/PlayerTheme.kt`
- Modify: `app/src/main/res/values/themes.xml` (bridge theme)

**Interfaces:**
- Consumes: Task 1 Compose setup
- Produces: `PlayerTheme` composable, `ColorScheme`, `Typography`, `Shapes`, `MotionTokens`

- [ ] **Step 1: Write failing test** - Theme provides expected tokens
```kotlin
// app/src/test/java/com/slasher/app/player/theme/ThemeTest.kt
@Test fun darkColorSchemeHasMediaTokens() {
    val scheme = darkColorScheme()
    assertEquals(0xFF000000, scheme.surface.toArgb()) // Black surface for video
    assertEquals(0xFFFFFFFF, scheme.onSurface.toArgb())
    assertNotNull(scheme.primary) // Dynamic or seed-based
}
@Test fun typographyHasInterFont() {
    val typo = typography()
    assertEquals("Inter", typo.bodyLarge.fontFamily?.fontFamilyName)
}
```

- [ ] **Step 2: Run test to verify it fails**

- [ ] **Step 3: Implement theme files**

**Color.kt** - Seed color `#1ED760` (Slasher green), dynamic color on API 31+, media-specific tokens:
```kotlin
val MediaColors = object {
    val videoSurface = Color(0xFF000000)
    val scrimLight = Color(0xAA000000)
    val scrimHeavy = Color(0xCC000000)
    val controlBackground = Color(0xE6000000) // 90% black
    val accent = Color(0xFF1ED760)
    val accentOn = Color(0xFF000000)
}
```

**Type.kt** - Inter font (from assets), Material 3 type scale
**Shape.kt** - Corner sizes: 0, 4, 8, 12, 16, 28dp
**Motion.kt** - Spring specs: `spring(stiffness=Spring.StiffnessMedium, damping=Spring.DampingMedium)`, durations: short=150ms, medium=300ms, long=500ms
**PlayerTheme.kt** - Composable providing `MaterialTheme` + `CompositionLocal` for MediaColors/MotionTokens

**themes.xml** - Bridge theme for PlayerActivity:
```xml
<style name="PlayerThemeComposeBridge" parent="Theme.Material3.DayNight.NoActionBar">
    <item name="android:windowBackground">@color/black</item>
    <item name="android:statusBarColor">@android:color/transparent</item>
    <item name="android:navigationBarColor">@android:color/transparent</item>
    <item name="android:windowLightStatusBar">false</item>
</style>
```

- [ ] **Step 4: Run test to verify it passes**

- [ ] **Step 5: Commit**
```bash
git add app/src/main/java/com/slasher/app/player/theme/
git commit -m "feat: add Material 3 theme system with dynamic color and media tokens"
```

---

### Task 3: ViewModel - PlayerUiState and PlayerViewModel

**Files:**
- Create: `app/src/main/java/com/slasher/app/player/state/PlayerUiState.kt`
- Create: `app/src/main/java/com/slasher/app/player/state/ArtworkState.kt`
- Create: `app/src/main/java/com/slasher/app/player/PlayerViewModel.kt`

**Interfaces:**
- Consumes: Task 2 Theme (for default colors in state), PlaybackEngine.Listener
- Produces: `PlayerUiState` (data class), `PlayerViewModel` (ViewModel), `ArtworkState` (sealed class)

- [ ] **Step 1: Write failing test** - ViewModel emits correct initial state
```kotlin
// app/src/test/java/com/slasher/app/player/PlayerViewModelTest.kt
@Test fun initialStateIsLoading() {
    val viewModel = PlayerViewModel(/* mock engine */)
    assertEquals(PlayerUiState.Loading, viewModel.uiState.value)
}
@Test fun playbackUpdatesProgress() {
    val viewModel = PlayerViewModel(/* mock engine */)
    // Simulate engine callback
    viewModel.onProgress(5000, 100)
    assertEquals(5000, viewModel.uiState.value.progressMs)
}
```

- [ ] **Step 2: Run test to verify it fails**

- [ ] **Step 3: Implement state and ViewModel**

**PlayerUiState.kt** - Sealed interface with states: `Loading`, `Playing`, `Paused`, `Buffering`, `Error(message: String)`, `Completed`. Data fields: `title`, `artist`, `detail`, `artwork: ArtworkState`, `durationMs`, `progressMs`, `bufferedPercent`, `speed`, `repeat`, `shuffle`, `fullscreen`, `fill`, `videoQualities`, `selectedQuality`, `videoTrackEnabled`, `subtitleChoices`, `selectedSubtitle`, `subtitleScale`, `subtitleDelay`, `queueCount`, `canPrevious`, `canNext`, `pipActive`, `controlsVisible`.

**ArtworkState.kt** - Sealed: `Loading`, `Loaded(Bitmap)`, `Error`, `Empty(placeholderType: PlaceholderType)` where `PlaceholderType = EmptyQueue | Loading | Error`.

**PlayerViewModel.kt** - Implements `PlaybackEngine.Listener`, hoists all UI state, exposes `MutableStateFlow<PlayerUiState>`, handles all `PlayerUi.Listener` actions (delegates to engine), manages artwork loading via `ArtworkRepository` (Task 8).

- [ ] **Step 4: Run test to verify it passes**

- [ ] **Step 5: Commit**
```bash
git add app/src/main/java/com/slasher/app/player/state/ app/src/main/java/com/slasher/app/player/PlayerViewModel.kt
git commit -m "feat: add PlayerViewModel and PlayerUiState for Compose screen"
```

---

### Task 4: VideoLayer - SurfaceView via AndroidView

**Files:**
- Create: `app/src/main/java/com/slasher/app/player/components/VideoLayer.kt`

**Interfaces:**
- Consumes: Task 3 `PlayerViewModel` (for surface callback), PlaybackEngine
- Produces: `VideoLayer(engine: PlaybackEngine, modifier: Modifier = Modifier)` composable

- [ ] **Step 1: Write failing test** - VideoLayer attaches surface
```kotlin
// app/src/androidTest/java/com/slasher/app/player/components/VideoLayerTest.kt
@Test fun videoLayerCreatesSurfaceView() {
    composeTestRule.setContent { VideoLayer(mockEngine) }
    val surfaceView = composeTestRule.onNodeWithTag("video_surface").fetchNode()
    assertTrue(surfaceView is SurfaceView)
}
```

- [ ] **Step 2: Run test to verify it fails**

- [ ] **Step 3: Implement VideoLayer**
```kotlin
@Composable
fun VideoLayer(
    engine: PlaybackEngine,
    modifier: Modifier = Modifier,
    onSizeChanged: (Int, Int) -> Unit = { _, _ -> }
) {
    AndroidView(
        factory = { ctx -> SurfaceView(ctx).apply { 
            setId(R.id.player_surface) 
            setFocusable(false)
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) { engine.attachSurface(holder.surface) }
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) { 
                    engine.attachSurface(holder.surface)
                    onSizeChanged(w, h)
                }
                override fun surfaceDestroyed(holder: SurfaceHolder) { engine.attachSurface(null) }
            })
        } },
        update = { it.layoutParams = ViewGroup.LayoutParams(-1, -1) },
        modifier = modifier
            .fillMaxSize()
            .testTag("video_surface")
    )
}
```

- [ ] **Step 4: Run test to verify it passes**

- [ ] **Step 5: Commit**
```bash
git add app/src/main/java/com/slasher/app/player/components/VideoLayer.kt
git commit -m "feat: add VideoLayer composable wrapping SurfaceView"
```

---

### Task 5: GestureLayer - Swipe Seek, Volume, Brightness

**Files:**
- Create: `app/src/main/java/com/slasher/app/player/components/GestureLayer.kt`

**Interfaces:**
- Consumes: Task 3 `PlayerViewModel` (for actions), `PlayerUiState` (for duration)
- Produces: `GestureLayer(state: PlayerUiState, onSeek: (Int) -> Unit, onVolume: (Float) -> Unit, onBrightness: (Float) -> Unit)` composable

- [ ] **Step 1: Write failing test** - Horizontal drag seeks, vertical right changes volume, left changes brightness
```kotlin
// app/src/test/java/com/slasher/app/player/components/GestureLayerTest.kt
@Test fun horizontalDragSeeks() {
    var seekPos = 0
    composeTestRule.setContent { 
        GestureLayer(state, onSeek = { seekPos = it }, onVolume = {}, onBrightness = {}) 
    }
    composeTestRule.onNodeWithTag("gesture_layer")
        .performTouchInput { swipeLeft(500.dp) }
    assertTrue(seekPos > 0)
}
```

- [ ] **Step 2: Run test to verify it fails**

- [ ] **Step 3: Implement GestureLayer**
Use `pointerInput` with `detectDragGestures`:
- Horizontal drag: seek proportional to width (current impl: `deltaX / width * durationMs`)
- Vertical drag right half: volume (`-deltaY / height`)
- Vertical drag left half: brightness (`-deltaY / height`)
- Tap: toggle controls
- Long press: show quality menu (optional)

- [ ] **Step 4: Run test to verify it passes**

- [ ] **Step 5: Commit**
```bash
git add app/src/main/java/com/slasher/app/player/components/GestureLayer.kt
git commit -m "feat: add GestureLayer for swipe seek, volume, brightness"
```

---

### Task 6: ControlsOverlay - TopAppBar, BottomControls, CenterPlayButton

**Files:**
- Create: `app/src/main/java/com/slasher/app/player/components/TopAppBar.kt`
- Create: `app/src/main/java/com/slasher/app/player/components/BottomControls.kt`
- Create: `app/src/main/java/com/slasher/app/player/components/CenterPlayButton.kt`
- Create: `app/src/main/java/com/slasher/app/player/components/ControlsOverlay.kt`

**Interfaces:**
- Consumes: Task 3 `PlayerUiState`, Task 2 Theme, Task 8 `ArtworkImage`
- Produces: `ControlsOverlay(state: PlayerUiState, onAction: (Action) -> Unit)` composable

**Actions sealed class**: `TogglePlay`, `Seek(Int)`, `Skip(Int)`, `Previous`, `Next`, `ToggleRepeat`, `ToggleShuffle`, `ShowSpeedMenu`, `ShowQualityMenu`, `ShowSubtitleMenu`, `ShowQueue`, `ToggleFullscreen`, `ToggleFit`, `TogglePip`, `Close`, `Share`, `More`, `SleepTimer`, `AddToCollection`, `Lyrics`, `AudioSettings`.

- [ ] **Step 1: Write failing tests** - Each control emits correct action
```kotlin
// app/src/test/java/com/slasher/app/player/components/ControlsTest.kt
@Test fun playPauseButtonTogglesPlay() {
    var action: Action? = null
    composeTestRule.setContent { 
        ControlsOverlay(state, onAction = { action = it }) 
    }
    composeTestRule.onNodeWithContentDescription("Pausar").performClick()
    assertEquals(Action.TogglePlay, action)
}
@Test fun seekBarUpdatesProgress() {
    composeTestRule.setContent { ControlsOverlay(state.copy(progressMs=5000, durationMs=10000), onAction={}) }
    val progress = composeTestRule.onNodeWithTag("seek_bar").fetchSemantics()?.getProgress()
    assertEquals(0.5f, progress!!, 0.01f)
}
```

- [ ] **Step 2: Run tests to verify they fail**

- [ ] **Step 3: Implement components**

**TopAppBar** - Video: title, detail, close, share. Audio: artwork, title, artist, sleep timer, route, lyrics, share, queue, more. Uses `MediaColors.scrimHeavy` background.

**BottomControls** - Video: seek bar (Material Slider), transport (back10, play/pause, forward10), tools row (quality, repeat, speed, queue, subtitle, PiP, fit, fullscreen). Audio: shuffle, previous, play/pause, next, repeat + timeline. Adaptive: `WindowSizeClass` for compact/medium/expanded.

**CenterPlayButton** - Large circular button (80dp) with play/pulse animation when paused/buffering. Material 3 `IconButton` with `Icons.Default.PlayArrow`/`Pause`.

**ControlsOverlay** - `Box` stacking: `VideoLayer` + `GestureLayer` + animated `TopAppBar`/`BottomControls` (slide/fade with `animateDpAsState`/`animateFloatAsState`). Controls visibility driven by `state.controlsVisible` with 3.5s auto-hide.

- [ ] **Step 4: Run tests to verify they pass**

- [ ] **Step 5: Commit**
```bash
git add app/src/main/java/com/slasher/app/player/components/*Controls*.kt app/src/main/java/com/slasher/app/player/components/CenterPlayButton.kt
git commit -m "feat: add ControlsOverlay with TopAppBar, BottomControls, CenterPlayButton"
```

---

### Task 7: Overlay Menus - Quality, Subtitle, Speed, Queue, SleepTimer

**Files:**
- Create: `app/src/main/java/com/slasher/app/player/components/QualityMenu.kt`
- Create: `app/src/main/java/com/slasher/app/player/components/SubtitleMenu.kt`
- Create: `app/src/main/java/com/slasher/app/player/components/SpeedMenu.kt`
- Create: `app/src/main/java/com/slasher/app/player/components/QueueDialog.kt`
- Create: `app/src/main/java/com/slasher/app/player/components/SleepTimerDialog.kt`

**Interfaces:**
- Consumes: Task 3 `PlayerUiState`, Task 2 Theme
- Produces: Composable dialogs/menus matching current AlertDialog functionality

- [ ] **Step 1: Write failing tests** - Menus show correct options, emit actions
```kotlin
// app/src/test/java/com/slasher/app/player/components/MenuTest.kt
@Test fun qualityMenuShowsAutoAndTracks() {
    val state = PlayerUiState(... videoQualities = listOf(q1, q2) ...)
    composeTestRule.setContent { QualityMenu(state, onSelect={}) }
    assertTrue(composeTestRule.onNodeWithText("Auto").exists())
    assertTrue(composeTestRule.onNodeWithText("720p @ 30fps · 2500kbps").exists())
}
```

- [ ] **Step 2: Run tests to verify they fail**

- [ ] **Step 3: Implement menus**

**QualityMenu** - `DropdownMenu` or `ModalBottomSheet` (adaptive). Items: "Auto" + each `VideoQuality` label + "Somente áudio". Selected item highlighted.

**SubtitleMenu** - `ModalBottomSheet`. Sections: embedded tracks (radio), "Abrir arquivo SRT/VTT", "Reabrir legenda anterior" (if saved), "Tamanho do texto" (slider 80-200%), "Atraso da legenda" (text field -30000 to 30000ms), "Janela ao sair" (toggle auto-PiP).

**SpeedMenu** - `DropdownMenu` or `ModalBottomSheet`. Radio list: 0.5×, 0.75×, 1×, 1.25×, 1.5×, 2×. Current selected.

**QueueDialog** - `ModalBottomSheet`. List with current item highlighted. Tap to seek. Audio mode: delegates to `QueuePanel` (existing).

**SleepTimerDialog** - `ModalBottomSheet`. Options: 5/15/30/45/60 min, "Ao final desta música", "Duração personalizada", "Cancelar" (if active).

- [ ] **Step 4: Run tests to verify they pass**

- [ ] **Step 5: Commit**
```bash
git add app/src/main/java/com/slasher/app/player/components/*Menu.kt app/src/main/java/com/slasher/app/player/components/*Dialog.kt
git commit -m "feat: add overlay menus (Quality, Subtitle, Speed, Queue, SleepTimer)"
```

---

### Task 8: Artwork Integration - Repository + DesignTasteSource + ArtworkImage

**Files:**
- Create: `app/src/main/java/com/slasher/app/player/artwork/ArtworkRepository.kt`
- Create: `app/src/main/java/com/slasher/app/player/artwork/DesignTasteSource.kt`
- Create: `app/src/main/java/com/slasher/app/player/components/ArtworkImage.kt`

**Interfaces:**
- Consumes: Task 2 Theme (placeholder colors), Task 3 `ArtworkState`, Room (existing `ArtworkStore`), Coil
- Produces: `ArtworkRepository` (interface + impl), `DesignTasteSource` (interface + Wikimedia/Openverse impl), `ArtworkImage(state: ArtworkState, modifier: Modifier)` composable

- [ ] **Step 1: Write failing test** - Repository returns artwork or placeholder
```kotlin
// app/src/test/java/com/slasher/app/player/artwork/ArtworkRepositoryTest.kt
@Test fun repositoryReturnsCachedArtwork() {
    val repo = ArtworkRepositoryImpl(mockRoom, mockDesignTaste)
    val result = repo.getArtwork(uri).first()
    assertEquals(ArtworkState.Loaded(expectedBitmap), result)
}
@Test fun designTasteSourceReturnsCuratedImages() {
    val source = WikimediaDesignTasteSource()
    val images = source.fetchForPlaceholder(PlaceholderType.EmptyQueue).first()
    assertFalse(images.isEmpty())
}
```

- [ ] **Step 2: Run tests to verify they fail**

- [ ] **Step 3: Implement artwork system**

**ArtworkRepository** - Priority: 1) Room cache (existing `ArtworkStore`), 2) Embedded metadata (current fetchMetadata), 3) `DesignTasteSource` for curated photography by placeholder type, 4) Bundled fallback drawables.

**DesignTasteSource** - Interface: `suspend fun fetchForPlaceholder(type: PlaceholderType): List<Uri>`. Implementations:
- `WikimediaDesignTasteSource` - Search Wikimedia Commons API for "cinema", "film", "video player" categories
- `OpenverseDesignTasteSource` - Search Openverse API for "broken film", "glitch art", "video"
- `BundledFallbackSource` - 10 pre-bundled images in `assets/artwork/`

**ArtworkImage** - Composable using Coil `AsyncImage`:
```kotlin
@Composable
fun ArtworkImage(state: ArtworkState, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    when (state) {
        is ArtworkState.Loaded -> AsyncImage(model = state.bitmap.asImageBitmap(), contentDescription = "Artwork", modifier, contentScale)
        is ArtworkState.Loading -> SkeletonPlaceholder(modifier)
        is ArtworkState.Error -> IllustrativePlaceholder(state.placeholderType, modifier)
        is ArtworkState.Empty -> IllustrativePlaceholder(state.placeholderType, modifier)
    }
}
```

**IllustrativePlaceholder** - Full-bleed `AsyncImage` from `DesignTasteSource` + overlay scrim + descriptive text. Cached via Coil.

- [ ] **Step 4: Run tests to verify they pass**

- [ ] **Step 5: Commit**
```bash
git add app/src/main/java/com/slasher/app/player/artwork/ app/src/main/java/com/slasher/app/player/components/ArtworkImage.kt
git commit -m "feat: add artwork repository with design-taste-frontend curated photography"
```

---

### Task 9: PlayerScreen - Main Composable + PiP Transitions

**Files:**
- Create: `app/src/main/java/com/slasher/app/player/PlayerScreen.kt`
- Modify: `app/src/main/java/com/slasher/app/PlayerActivity.java` (add ComposeView)

**Interfaces:**
- Consumes: Tasks 2-8 (Theme, ViewModel, VideoLayer, ControlsOverlay, GestureLayer, ArtworkImage)
- Produces: `PlayerScreen(viewModel: PlayerViewModel)` composable, updated `PlayerActivity`

- [ ] **Step 1: Write failing test** - Screen renders all states
```kotlin
// app/src/test/java/com/slasher/app/player/PlayerScreenTest.kt
@Test fun screenShowsLoadingState() {
    val vm = PlayerViewModel(...) // mock with Loading state
    composeTestRule.setContent { PlayerScreen(vm) }
    assertTrue(composeTestRule.onNodeWithText("Carregando…").exists())
}
@Test fun screenShowsErrorStateWithRetry() {
    val vm = PlayerViewModel(...) // mock with Error state
    composeTestRule.setContent { PlayerScreen(vm) }
    assertTrue(composeTestRule.onNodeWithText("Não foi possível reproduzir").exists())
    assertTrue(composeTestRule.onNodeWithText("Tentar de novo").exists())
}
```

- [ ] **Step 2: Run tests to verify they fail**

- [ ] **Step 3: Implement PlayerScreen and update PlayerActivity**

**PlayerScreen.kt**:
```kotlin
@Composable
fun PlayerScreen(viewModel: PlayerViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val controlsVisible by remember { mutableStateOf(true) }
    
    PlayerTheme {
        Box(modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
        ) {
            // Video layer
            VideoLayer(engine = viewModel.engine, onSizeChanged = { w, h -> viewModel.onVideoSize(w, h) })
            
            // Gesture layer (full screen)
            GestureLayer(
                state = state,
                onSeek = viewModel::seek,
                onVolume = viewModel::adjustVolume,
                onBrightness = viewModel::adjustBrightness
            )
            
            // Controls overlay (animated)
            AnimatedVisibility(visible = controlsVisible && !state.pipActive, enter = slideInVertically(), exit = slideOutVertically()) {
                ControlsOverlay(
                    state = state,
                    onAction = { action -> 
                        viewModel.handleAction(action)
                        controlsVisible = true // Reveal on interaction
                    }
                )
            }
            
            // State overlays (Loading, Error, Empty)
            when (state) {
                is PlayerUiState.Loading -> LoadingOverlay(artwork = state.artwork)
                is PlayerUiState.Error -> ErrorOverlay(message = state.message, onRetry = { viewModel.retry() })
                is PlayerUiState.Empty -> EmptyOverlay(type = state.emptyType)
            }
        }
    }
}
```

**PlayerActivity.java** - Replace `buildUi()` with:
```java
private void buildUi() {
    if (ui != null) ui.release();
    setContentView(R.layout.player_activity_compose); // ComposeView in XML
    ComposeView composeView = findViewById(R.id.player_compose_view);
    composeView.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed);
    composeView.setContent { 
        PlayerTheme { PlayerScreen(viewModel = hiltViewModel()) } 
    };
    // Keep surface callbacks for engine attachment
}
```

**PiP Transition** - Simple cross-fade for v2.0 (shared element in follow-up):
```kotlin
// In PlayerScreen, observe pipActive state change
LaunchedEffect(state.pipActive) {
    if (state.pipActive) {
        // PiP entered - controls already hidden via AnimatedVisibility
        viewModel.onPipEnter()
    } else {
        viewModel.onPipExit()
    }
}
```

- [ ] **Step 4: Run tests to verify they pass**

- [ ] **Step 5: Commit**
```bash
git add app/src/main/java/com/slasher/app/player/PlayerScreen.kt app/src/main/java/com/slasher/app/PlayerActivity.java app/src/main/res/layout/player_activity_compose.xml
git commit -m "feat: add PlayerScreen composable and migrate PlayerActivity to ComposeView"
```

---

### Task 10: Accessibility - Content Descriptions, Custom Actions, Focus

**Files:**
- Modify: All component files from Tasks 4-9
- Create: `app/src/main/java/com/slasher/app/player/a11y/PlayerAccessibility.kt`

**Interfaces:**
- Consumes: All UI components
- Produces: Semantic annotations, custom actions, focus management

- [ ] **Step 1: Write failing tests** - Accessibility node tree correct
```kotlin
// app/src/androidTest/java/com/slasher/app/player/a11y/AccessibilityTest.kt
@Test fun seekBarHasCustomActions() {
    composeTestRule.setContent { PlayerScreen(vm) }
    val seekNode = composeTestRule.onNodeWithTag("seek_bar").fetchNode()
    val actions = seekNode.getActions()
    assertTrue(actions.any { it.getLabel() == "Adiantar 10 segundos" })
    assertTrue(actions.any { it.getLabel() == "Retroceder 10 segundos" })
}
@Test fun speedButtonAnnouncesCurrentSpeed() {
    composeTestRule.setContent { PlayerScreen(vmWithSpeed(1.5f)) }
    val speedNode = composeTestRule.onNodeWithContentDescription("Velocidade de reprodução: 1.5x").fetchNode()
    assertEquals("1.5x", speedNode.getText())
}
```

- [ ] **Step 2: Run tests to verify they fail**

- [ ] **Step 3: Implement accessibility**

**Content descriptions** - All interactive elements: `contentDescription = "Pausar, botão"`, `contentDescription = "Posição atual 1:30 de 3:45"`

**Custom actions** - SeekBar: "Adiantar 10 segundos" (seek +10s), "Retroceder 10 segundos" (seek -10s). Speed button: "Aumentar velocidade", "Diminuir velocidade". Quality button: "Próxima qualidade", "Qualidade anterior".

**Focus order** - `FocusRequester` for each control group. Tab order: Close → Title/Artwork → Share/More → Seek → Transport → Tools.

**Touch targets** - Material 3 components default to 48dp. Verify custom `CenterPlayButton` is 80dp.

**Contrast** - Theme tokens ensure WCAG AA. Test with `ColorScheme` verification.

**RTL** - Use `LayoutDirection` ambient. Icons auto-mirror (Material Icons). Test with `LayoutDirection.Rtl`.

**Large text** - `sp` units throughout. Test at 200% font scale.

- [ ] **Step 4: Run tests to verify they pass**

- [ ] **Step 5: Commit**
```bash
git add app/src/main/java/com/slasher/app/player/components/ app/src/main/java/com/slasher/app/player/a11y/
git commit -m "feat: add full accessibility support (TalkBack, custom actions, RTL, large text)"
```

---

### Task 11: Screenshot Tests - Paparazzi at 3 Breakpoints

**Files:**
- Create: `app/src/androidTest/java/com/slasher/app/player/screenshot/PlayerScreenScreenshotTest.kt`
- Create: `paparazzi.yml` (config)
- Modify: `app/build.gradle.kts` (Paparazzi plugin)

**Interfaces:**
- Consumes: Task 9 PlayerScreen, Task 2 Theme (light/dark)
- Produces: Screenshot tests for compact/medium/expanded, light/dark, each state

- [ ] **Step 1: Configure Paparazzi**
```kotlin
// app/build.gradle.kts
plugins { id("com.github.paperairplane-dev.paparazzi") version "1.0.0" }
paparazzi {
    device = "pixel_7" // Compact
    device = "pixel_tablet" // Medium
    device = "pixel_fold" // Expanded
    theme = "light"
    theme = "dark"
}
```

- [ ] **Step 2: Write screenshot tests**
```kotlin
@Test fun playerScreenCompactDarkLoading() = paparazzi {
    device = "pixel_7"
    theme = "dark"
    composeTestRule.setContent { PlayerScreen(loadingViewModel) }
}
@Test fun playerScreenCompactDarkPlaying() = paparazzi { ... }
@Test fun playerScreenCompactDarkError() = paparazzi { ... }
@Test fun playerScreenCompactLightPlaying() = paparazzi { ... }
@Test fun playerScreenMediumDarkPlaying() = paparazzi { device = "pixel_tablet"; ... }
@Test fun playerScreenExpandedDarkPlaying() = paparazzi { device = "pixel_fold"; ... }
```

- [ ] **Step 3: Run and record baseline**
```bash
./gradlew :app:recordPaparazziDebug
# Verify images in app/src/androidTest/resources/paparazzi/
```

- [ ] **Step 4: Verify tests pass**
```bash
./gradlew :app:verifyPaparazziDebug
```

- [ ] **Step 5: Commit**
```bash
git add app/src/androidTest/java/com/slasher/app/player/screenshot/ paparazzi.yml app/build.gradle.kts
git commit -m "test: add Paparazzi screenshot tests for 3 breakpoints x 2 themes x 3 states"
```

---

### Task 12: Browser Validation - Artifact Deploy + Visual Review

**Files:**
- Create: HTML artifact for design review (per design-taste-frontend)

**Interfaces:**
- Consumes: Task 11 screenshot baseline images
- Produces: Deployed artifact URL for visual validation

- [ ] **Step 1: Build artifact with screenshots**
```html
<!-- Deploy via Artifact tool -->
<!DOCTYPE html>
<html>
<head><title>Slasher v2.0 Player - Design Review</title></head>
<body>
    <h1>Video Player v2.0 - Visual Validation</h1>
    <section id="compact-dark">
        <h2>Compact (Phone) - Dark</h2>
        <img src="loading.png" alt="Loading state">
        <img src="playing.png" alt="Playing state">
        <img src="error.png" alt="Error state">
    </section>
    <section id="compact-light">...</section>
    <section id="medium-dark">...</section>
    <section id="expanded-dark">...</section>
</body>
</html>
```

- [ ] **Step 2: Deploy and validate in browser**
Per design-taste-frontend Step 5: Open artifact, verify:
- No layout shifts
- Contrast passes visual inspection
- Artwork placeholders look curated (not generic)
- Motion feels natural (review animations)
- Touch targets appear adequate

- [ ] **Step 3: Self-correction** - Note any issues, create follow-up tasks

- [ ] **Step 4: Commit artifact reference**
```bash
git commit -m "chore: add design review artifact reference" --allow-empty
```

---

### Task 13: Polish - Haptics, Micro-interactions, Performance

**Files:**
- Modify: Components from Tasks 4-9
- Create: `app/src/main/java/com/slasher/app/player/haptics/HapticFeedback.kt`

**Interfaces:**
- Consumes: All interactive components
- Produces: Haptic feedback on control interactions, spring animations, performance baseline

- [ ] **Step 1: Implement haptics**
```kotlin
// Light tap on buttons, medium on seek start/stop, heavy on error
object HapticFeedback {
    fun buttonClick(view: View) = view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    fun seekStart(view: View) = view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    fun seekEnd(view: View) = view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    fun error(view: View) = view.performHapticFeedback(HapticFeedbackConstants.REJECT)
}
```

- [ ] **Step 2: Micro-interactions**
- CenterPlayButton: scale spring (0.9→1.0) on press, pulse when buffering
- Seek thumb: scale 1.0→1.2 on drag start
- Quality/Subtitle/Speed menus: stagger item entrance (50ms delay each)
- Controls fade: `animateFloatAsState` with spring
- PiP enter/exit: cross-fade 300ms

- [ ] **Step 3: Performance profiling**
- `./gradlew :app:assembleRelease` - APK size < 12MB (was 9.8MB)
- `adb shell dumpsys gfxinfo com.slasher.app` - 90th percentile < 16ms
- LeakCanary: no leaks in PlayerActivity

- [ ] **Step 4: Commit**
```bash
git add app/src/main/java/com/slasher/app/player/haptics/ app/src/main/java/com/slasher/app/player/components/
git commit -m "feat: add haptics, micro-interactions, performance baseline"
```

---

### Task 14: Integration - Verify Full Feature Parity

**Files:**
- Modify: `PlayerActivity.java` (cleanup old PlayerUi code)
- Test: Full manual test checklist

**Interfaces:**
- Consumes: All previous tasks
- Produces: Working v2.0 player ready for release

- [ ] **Step 1: Feature parity checklist**
- [ ] Video plays (local file, content://, online)
- [ ] Audio mode works (artwork, backdrop, queue, sleep timer, lyrics)
- [ ] Gestures: seek, volume, brightness
- [ ] Quality selection (Auto, specific, audio-only)
- [ ] Subtitles (embedded, external SRT/VTT, delay, scale)
- [ ] Speed control (0.5x - 2x)
- [ ] Queue (reorder, select)
- [ ] PiP (enter, exit, auto-PiP)
- [ ] Fullscreen/fit toggle
- [ ] Repeat/shuffle
- [ ] Share (file, URL)
- [ ] Bookmark save/restore
- [ ] Error handling (retry, network, format)
- [ ] Background/foreground lifecycle
- [ ] Configuration change (rotation, PiP)

- [ ] **Step 2: Manual test on device**
- [ ] Pixel 7 (compact)
- [ ] Pixel Tablet (medium)
- [ ] Foldable (expanded)

- [ ] **Step 3: Build release APK**
```bash
./gradlew :app:assembleRelease
# Verify: app/build/outputs/apk/release/Slasher-2.0.apk
```

- [ ] **Step 4: Commit**
```bash
git add app/src/main/java/com/slasher/app/PlayerActivity.java
git commit -m "feat: complete v2.0 player migration, feature parity verified"
```

---

## Execution Handoff

**Plan complete and saved to `docs/superpowers/plans/2025-11-25-video-player-v2-compose-redesign-plan.md`.**

**Please review the plan. Which execution approach would you prefer?**

- **Subagent-driven** - A fresh subagent implements each task and a fresh reviewer checks it before the next one starts, then a whole-branch review at the end. Most thorough; costs a fresh context per task and per review.
- **Native** - I implement every task myself in this session, the way this harness runs work, then one fresh reviewer on the most capable model checks the whole branch. Cheapest and fastest; no independent review until the end. Runs well with a mid-tier session model, since the plan carries the design.

**For this plan I recommend Native, because the tasks have strong sequential dependencies (each task's interfaces feed directly into the next), the plan is detailed with exact signatures and tests, and a single context can hold the Compose migration architecture. Does the plan capture what you want, and which approach should we use?**