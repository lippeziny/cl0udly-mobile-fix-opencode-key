---
name: game
description: "Make a game that plays well on a phone: 2D or 3D, touch controls, sound, saved progress, playable in the app's preview and ready to become an APK. Use when the user asks for a game or to improve one."
---

# Game

Make a small game that feels good, not a big one that half works. One idea, playable in the first five seconds.

## 1. Decide in three lines

What the player does, what makes them lose, why they try again. Pick the look: a palette of four or five colours and one kind of shape.

## 2. The tools

- **Plain canvas** for simple 2D (arcade, puzzle, cards). No download, the smallest and fastest.
- **Phaser 3** for many sprites, physics, tile maps; **three.js** for 3D. They live in `~/.cl0udly/kits/games`. If `ready` is missing there,
  run `bash ~/.cl0udly/kits/games-setup.sh` (2 MB). Copy the file you use into the game's folder (three.js needs both `three.module.min.js` and `three.core.min.js`). Never link a CDN: the game must work offline.

One folder: `index.html`, `game.js`, `assets/`. Draw art in code or as SVG, unless the user gives pictures. Use only sounds you make with WebAudio or that the user gives.

## 3. Rules of a phone game

- `<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover, user-scalable=no">`, `touch-action: none`, no scrolling, `env(safe-area-inset-*)` around buttons.
- Canvas sized to the window times `Math.min(devicePixelRatio, 2)`, resized with it.
- Pointer events, so touch and mouse both work. Controls under the thumbs, at least 48 px, and visible: no keyboard-only actions. Keys as an extra.
- A fixed time step: `acc += Math.min(dt, 0.1)`, update in steps of 1/60 s, draw once per `requestAnimationFrame`. Speed must not depend on the screen.
- Pause on `visibilitychange`. Start sound after the first touch. A mute button.
- No new objects in the loop: reuse arrays of bullets and particles.
- Best result in `localStorage`, inside try/catch.

## 4. What makes it feel good

Answer every touch in the same frame. A little squash on jumps and hits, a short shake (under 150 ms) on impact, a sound for each action,
difficulty that grows slowly, a restart in one tap without a loading screen.

## 5. Check and hand over

Run `node --check game.js`. Walk through the code once as a player: start, play, lose, restart, turn the phone. Open it in the app's
preview and tell the user how to play in one line. Then offer to make it an app they can install (the `android-app` skill).
