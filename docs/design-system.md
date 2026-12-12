# Watchera design rules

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
- Press feedback, exactly: scale to 0.88-0.90 and opacity to 0.65-0.70 over
  120 ms, with `indication = null` so no ripple is drawn.
- Every navigation slides in the reading direction.
- Expanding actions use a capsule that grows in place, not a dropdown menu.
  Animate its width with `animateContentSize` on a no-bounce spring
  (`DampingRatioNoBouncy`, `StiffnessMediumLow`) and let the icons fade and
  expand horizontally over 140-220 ms, so a second press can reverse it and the
  controls next to it never move.
- Animate the transition, not the content: no spinning, no bouncing rows.

## States
- Loading shows a skeleton that reserves the real height, so nothing jumps or
  flashes. Never a bare spinner where a shape is known.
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
