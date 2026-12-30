# Batch F field protocol (Kenny)

Run this on a real device after installing the tagged Batch F build. Do the
steps in order, then copy one Diagnostics report after the last step and check
the eyeball list.

## One paste after use

1. Complete every step below.
2. Open **Settings → Data & Backup → Diagnostics** and tap copy.
3. Paste the **single** Diagnostics report into the relay message, with the
   build tag and device name.

The report is counts-only for routing/aspect/DV-suppression decisions. Do not
add titles or URLs.

## Steps

1. **Portrait phone aspect** — play a title on a portrait phone. Cycle
   Fit → Zoom → Fill → 16:9 → 4:3. Zoom must crop to cover the portrait
   screen (not pin 4:3); Fill must stretch; forced 16:9/4:3 must pin a
   misflagged stream. Open PiP (Home) and return to fullscreen: Zoom must
   survive the round trip.
2. **Anime routing** — with **Play Anime in MPV** on, open an anime title on a
   host family that already worked in ExoPlayer. It must open in MPV.
3. **Download airplane mode** — download a title, turn on airplane mode, then
   start it. It must play from local bytes. Force a failure: no engine-switch
   offer and no network request; External is refused.
4. **Kids in-player gate** — switch to a kids profile, open a title, open the
   player panel and press Night Mode, Tunneling, Buffer, Auto-play next or
   Audio Output. The parent PIN gate must appear; dismissing it must leave
   the value unchanged.
5. **Profile switch keeps device answers** — on an adult profile set
   **Dolby Vision Strip All + Match Content Frame Rate (AFR) + Audio Output
   Passthrough**. Switch to the kids profile: the same device answers must
   hold (kids inherits the living-room Strip-All and all device-store rows).
   Switch back: still unchanged.
6. **Downmix in Auto** — on a passthrough-capable title with **Audio Output
   Auto**, move the Downmix pill. The audio must change audibly and INFO must
   show decode/tuning engaged.

## Eyeball list

- [ ] Portrait phone Zoom zooms; Fill fills; 16:9 and 4:3 pin a misflagged stream.
- [ ] Zoom survives fullscreen → PiP → fullscreen.
- [ ] Anime title opens MPV with the toggle on.
- [ ] Download failure in airplane mode offers no engine switch and makes no network request.
- [ ] Kids in-player global rows ask for the parent PIN; value does not change without it.
- [ ] Adult Strip-All + AFR + Passthrough carry unchanged across a kids switch and back.
- [ ] Downmix pill is audible in Auto and INFO flips to decode/tuning engaged.
- [ ] Live speed is labeled with its live-edge effect.
- [ ] One Diagnostics paste attached after use.
