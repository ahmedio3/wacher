# ARIA design rules

Every screen follows these. They come from the app's own history, not from a
template, and they are the reason it feels calm instead of busy.

## Feel
- iOS-inspired, quiet, one idea per screen. When in doubt, remove.
- Nothing competes: one primary action, the rest secondary and smaller.
- Arabic-first, right to left, and never mirrored by accident (see RTL below).

## Layout
- Edge to edge. Draw behind the status and navigation bars and pad content with
  the proper insets (`statusBarsPadding`, `navigationBarsPadding`), instead of
  putting a solid bar at the top of the screen.
- No fixed headers. Controls float over the content: round buttons and capsules
  with a translucent or surface fill, small shadows, and nothing solid behind
  them.
- Content scrolls under the floating controls; give the list a top content
  padding equal to the floating bar's height instead of a header row. Use
  `FloatingScreenControls` and `FloatingControlsHeight` (76dp) from
  `ui/components/navigation`, never a new header bar.
- A control is never larger than what it holds. Rows are as tall as their text.

## Motion
- Gentle, short, spring-based: 150-250 ms fades and scales, springs on press.
- No ripple anywhere: the theme provides a null indication and a null ripple
  configuration, so every press is the shared scale-and-fade instead.
- Press feedback has three tiers by control size (`PressTier` in
  `ui/components/Feel.kt`): small round buttons scale to 0.88 / fade to 0.65,
  chips and tabs to 0.94 / 0.75, cards to 0.97 / 0.82. Pressing is a 120 ms
  tween; releasing springs back with a soft overshoot.
- Haptics are light and rare (`AriaHaptic` in `Feel.kt`): long press, menu or
  sheet opening, tab/season switching, hitting a volume/brightness limit,
  delete, skip-intro and quality choice. Nothing else vibrates, and the
  settings toggle «الاهتزاز اللمسي» silences all of it.
- Floating surfaces share one material (`floatingMaterial`): solid fill (no
  blur, no glass), a 0.5dp hairline border and one light 10dp shadow — never
  two stacked shadows. The bottom dock keeps its own fill colours.
- Touch targets are at least 44dp even when the drawn control is smaller
  (`touchTargetAtLeast`, `AriaChip`): the shape stays small, the hit area
  grows, and layout does not move.
- The dock capsule glides on a calm spring (damping 0.86, stiffness 170):
  slower, with barely any overshoot.
- Navigation is an iOS stack (1.4.2): a push slides the new screen over
  the old one, which drifts only 30% and dims; a pop reverses it. Tabs
  crossfade — they are siblings, not a stack. The curve is the iOS one
  (`IosNavEasing`, 380ms). Dragging from the leading edge (22dp strip)
  pulls the stack back with the finger, previous screen parallaxing
  underneath, tick at 35%, spring back if released short; the player
  never takes this gesture.
- Long-pressing a show card lifts it into the iOS context menu
  (`IosContextMenu`): card grows slightly over a dim, actions under it.
  The options are the card's existing ones; only the presentation is
  shared.
- Rows and grid cards delete by swiping toward the leading edge
  (`SwipeToDelete`): short swipe snaps the red action open, long swipe
  deletes with a tick at the threshold; bulk deletes (a whole series)
  require the explicit tap. List neighbours glide with `animateItem`
  (`AriaItemPlacementSpec`) instead of snapping.
- Pull-to-refresh only where a refresh means something (home rails,
  re-verifying download files); local Room lists update themselves.
- The image viewer follows iOS Photos: swipe down to dismiss with the
  finger, tap hides the chrome, pinch zooms at the touch point with
  rubber-band bounds, saved images page sideways.
- The featured carousel parallaxes lightly and its auto-advance pauses
  off-screen or in the background.
- Expanding actions use a capsule that grows in place, not a dropdown menu.
  Animate its width with `animateContentSize` on a no-bounce spring
  (`DampingRatioNoBouncy`, `StiffnessMediumLow`) and let the icons fade and
  expand horizontally over 140-220 ms, so a second press can reverse it and the
  controls next to it never move.
- Animate the transition, not the content: no spinning, no bouncing rows.

## States
- Loading shows a skeleton that reserves the real height, so nothing jumps or
  flashes. Never a bare spinner where a shape is known.
- Empty states wait for the data to settle (`rememberSettledEmpty`): local
  lists start empty before Room answers, and the empty line must not flash.
- Every menu is `AriaMenu`/`AriaMenuRow` and every segmented control is
  `AriaSegmented` (sliding pill, layout-direction aware); the menu colour
  setting applies to all of them. Menu dots are horizontal, iOS-style.
- Empty states say what will appear there, in one calm line, centred.
- Errors say what happened and offer the next step, in the same voice.

## Type
- Arabic: IBM Plex Sans Arabic (already wired through the theme).
- Latin labels, numbers and codes: JetBrains Mono.
- Sizes: title 22-24sp bold, row title 14sp semibold, secondary text 11-13sp at
  65% of the on-surface colour, never below 65% (contrast).
- One weight jump per screen at most; no all-caps.

## Colour and shape
- Theme colours only; no ad-hoc hex except brand marks (source badges, gold
  frame).
- Corners: 10-12dp for small controls, 16-22dp for cards and sheets, full
  capsules for pills and toggles.
- Borders are 1dp at 16-60% alpha; never a hard black line.

## RTL
- Default to `Start`/`End` so Arabic mirrors correctly.
- Use physical sides (`AbsoluteAlignment.CenterRight`) only where geometry
  demands it, for example when a touch coordinate or a drawn shape is physical.
- Numbers, durations and Latin identifiers stay left to right inside Arabic
  text.

## Data and images
- Posters: `w185`/`w342` for lists, `original` only in a viewer.
- One image cache for the whole app; small lists, small requests.
- Prefer a local read over a network call; cache what repeats.
