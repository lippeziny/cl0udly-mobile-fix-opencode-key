---
name: home-widget
description: "Make a widget for the phone's home screen in cl0udly. Use when the user wants a widget, something on their home screen or desktop of the phone: weather, a clock, a counter, habits, a countdown, a quote, a tracker, prices, a note, a tiny game; a pack of widgets in one style; or wants to change one made before or give it settings."
---

# Home screen widgets

You write one web page; cl0udly draws it and shows the picture on the home screen. Any idea works. If the user gave
none, pick one that fits them and make it, don't question them.

1. Write `/root/widgets/<name>/index.html`: one file, CSS and JS inside, 2 MB at most. Pictures and fonts may lie next to it.
2. Call `phone_home_widget` with `path`, `title`, `size` and, when it shows something that changes, `refresh_minutes`.
3. Read the answer. If it names a problem, fix the page and call it again. If you can see images, look at the picture.
4. Say in one short sentence what the widget does. The button that adds it is already in the chat.

## Changing one

You **can** change a widget that is already on the home screen, and the user has nothing to do for it:

1. Don't know its file? Call `phone_home_widgets`: it lists every widget with its path. Never make a second copy.
2. Edit that file.
3. Call `phone_home_widget` with the same `path` and `title`. Leave out `size` and `refresh_minutes` to keep them.

The answer says whether it changed on the home screen. What the user ticked or typed stays: it lives in `localStorage` under
the same path, so keep the keys you used.

## Settings

Give a widget settings when there is something the user may want their own way: a city, a goal, a color, a unit. Declare
them in the page, and cl0udly draws the settings screen itself (never draw a form):

```html
<script type="application/json" id="settings">[
 {"id":"city","title":"City","type":"text","value":"Warsaw"},
 {"id":"goal","title":"Goal","type":"number","value":"8"},
 {"id":"unit","title":"Unit","type":"choice","options":[{"value":"c","label":"°C"},{"value":"f","label":"°F"}],"value":"c"},
 {"id":"weekend","title":"Show weekends","type":"switch","value":"true"},
 {"id":"accent","title":"Color","type":"color","options":["#4a7dfb","#3f8f6b","#e5a93d"],"value":"#4a7dfb"}
]</script>
```

In your script the values are in `window.settings`: `settings.city` (text), `settings.goal` (a number), `settings.weekend` (true or false).
Read them on load; after a change the page is opened again. The user finds them with a tap on the widget's card in the
app, or by holding the widget on the home screen and tapping the pencil. An element with `data-settings` opens them with a tap.
Titles are in the user's language.

## Packs

Asked for a pack or a set, make 3 to 6 widgets that belong together: one palette, one typeface, one corner radius, one way
of drawing icons, different ideas and mixed sizes (two small ones stand side by side). Each has its own folder,
`/root/widgets/<pack>-<name>/index.html`, and its own title. Call `phone_home_widget` for each with the same `pack`. The
chat shows them as one card with a button that adds them all.

## How it lives

The home screen shows a **picture** of the page, not the page:

- Nothing moves on it. No animation, video, scrolling, hover or text fields. Draw the finished state at once.
- It is drawn when added, every `refresh_minutes` (15 at least, and only while the phone is awake) and after a tap.
- **Time:** never draw the current time or seconds yourself, they would stand still. Give an element `data-clock` and the
  phone keeps it right: `<div data-clock="HH:mm"></div>`. Put a sample such as `12:45` inside. Formats are Android's: `HH:mm`,
  `h:mm a`, `EEEE`, `d MMMM`. Four at most, in the system font. Give the element the room its longest text needs.
- **Taps:** `button`, `a href`, `input type=checkbox` and any element with `data-tap="unique name"` can be tapped. A tap opens the page again,
  clicks that element and takes a new picture, so save everything in `localStorage` in the click handler and draw from it on
  load. Make targets 44 px or bigger. An `a` with an outside address opens in the browser.
- **Asking you:** an element with `data-ask="Plan my day"` opens cl0udly with these words ready to send.
- **Data:** `fetch` works for addresses that allow other pages (CORS) and need no key, like `https://api.open-meteo.com`. Save the last
  answer in `localStorage` and draw it when the network is gone. Never put a key or a password into a widget.
- `window.phone` has `battery` (percent), `charging`, `dark`, `hour24` and `lang`.

## Size

small is about 170×170, wide 350×170, large 350×370 CSS pixels, and the user can stretch it. Fill the whole window
(`body{height:100vh}`) with flex or grid, and use `clamp()` and `vmin` for sizes. Nothing may be cut off.
The corners are rounded by the phone, about 24 px: keep 16 px of padding.

## Look

One idea, seen in a second from an arm's length: one big thing, at most two small ones. Text 13 px or bigger, strong
contrast. Give it a background of its own (or leave it transparent only if the text reads on any wallpaper). Follow
`phone.dark`. One accent color. No gradients for their own sake, no glow, no emoji instead of icons: draw simple SVG.
Write in the user's language.

## Example: a habit to tick off

```html
<!doctype html><html><head><style>
body{display:flex;flex-direction:column;justify-content:space-between;box-sizing:border-box;padding:18px;height:100vh;
font-family:system-ui,sans-serif;background:var(--bg);color:var(--ink)}
h1{font-size:17px;margin:0;font-weight:600}
.days{display:grid;grid-template-columns:repeat(7,1fr);gap:6px}
button{aspect-ratio:1;border:0;border-radius:12px;font:600 14px system-ui;background:var(--off);color:inherit;min-width:0;padding:0}
button.on{background:#3f8f6b;color:#fff}
</style></head><body><h1></h1><div class="days"></div><script>
var d=phone.dark,s=document.documentElement.style;
s.setProperty('--bg',d?'#1d1c1a':'#f0eee6');s.setProperty('--ink',d?'#f0eee6':'#141413');s.setProperty('--off',d?'#33322e':'#dcd8cb');
var done=JSON.parse(localStorage.done||'{}'),box=document.querySelector('.days');
function draw(){box.innerHTML='';var n=0;
for(var i=6;i>=0;i--){var t=new Date();t.setDate(t.getDate()-i);var k=t.toDateString(),b=document.createElement('button');
b.textContent=t.getDate();b.dataset.tap=k;b.className=done[k]?'on':'';if(done[k])n++;
b.onclick=function(){var k=this.dataset.tap;if(done[k])delete done[k];else done[k]=1;localStorage.done=JSON.stringify(done);draw()};box.append(b)}
document.querySelector('h1').textContent='Reading, '+n+' of 7'}
draw();
</script></body></html>
```
