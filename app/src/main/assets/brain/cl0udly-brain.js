// cl0udly's working rules for OpenCode, loaded from the config's plugin folder.
// Same file in cl0udly for desktop and on the phone; the apps write cl0udly-brain.json next to
// the plugin folder and this file re-reads it on every request, so changes apply without a restart.
//
// What it does, after DeepSeek Harness's tool-result pruner, spill policy and repeat-tool guard:
//  - a long tool result is cut to its head and tail; the whole text goes to a file the model can read in parts;
//  - the same tool called again with the same arguments gets a reminder to change approach (3rd, 5th, 8th time);
//  - the system prompt gets short rules: terse replies, check every step before handing work back,
//    and the list of helper models with what each one costs;
//  - before each request, tool results from earlier turns are shrunk to their head and tail (the stored
//    chat keeps them whole): the model has already acted on them, so they don't cost tokens again;
//  - inside one long task the same is done in steps: once the results pile up, all but the newest are shrunk at once,
//    so a task of a hundred steps doesn't send everything it ever read again with each of them;
//  - a command gets a time limit, the user's setting, whatever the model asked for;
//  - OpenCode's own compaction is turned on with pruning of old tool output;
//  - pictures the agent looked at don't pile up in the request (the newest stay), and text cut through the middle
//    of an emoji is repaired: strict providers refuse such a request as "invalid JSON";
//  - after a provider refused a request as too big, the next ones of that chat are made smaller, so compacting it works;
//  - a helper starts knowing the conversation: before each task call its brief gets what the user
//    wrote, what the lead answered and what the other helpers reported (newest first, cut to a size),
//    so the helpers and the lead work as one team instead of strangers.
import { readFileSync, mkdirSync, writeFileSync } from "node:fs"
import { tmpdir } from "node:os"
import { join, dirname } from "node:path"
import { fileURLToPath } from "node:url"

const here = dirname(fileURLToPath(import.meta.url))
const settingsFile = join(here, "..", "cl0udly-brain.json")
const spillDir = join(tmpdir(), "cl0udly-spill")

function settings() {
  try { return JSON.parse(readFileSync(settingsFile, "utf8")) } catch { return {} }
}

const STYLE = `## How to work
- Be brief. Start with the result. No restating the task, no filler, no summaries of what you are about to do.
- Format replies in Markdown, the app renders it: \`backticks\` for file names, paths, commands and values; **bold** for the key word of a point; bullet lists for several points; ## headings only when a reply has sections. A one-line answer stays plain.
- Plan in a line or two, then act. Read only what you need: search (grep, glob) before opening files, read long files in ranges, keep command output short (pipe through head, tail or grep).
- Check every step yourself before going on: after an edit re-read the changed lines; after a change run the build, the tests or the command that proves it works. If a check fails, fix it and check again.
- Never hand back work you have not checked. When something could not be checked, say exactly what and why.
- Do not repeat a tool call with the same arguments. If a result did not help, change the approach.
- Don't re-read a file you already read unless it changed; edit with the smallest unique snippet.
- A command that never ends by itself (a dev server, a watcher) goes to the background with its output in a file: \`nohup cmd > /tmp/x.log 2>&1 &\`. Every command has a time limit; split longer work or run it in the background and look at the log.
- Put independent tool calls in one step instead of one per step.
- Long tool output is cut to its beginning and end; the full text is in the file named in the note. Read the part you need from it instead of running the command again.`

function helpersBlock(s) {
  const list = Array.isArray(s.helpers) ? s.helpers : []
  if (!list.length) return null
  const lines = list.map((h) => `- ${h.name}: ${h.label}${h.cost ? ` (${h.cost})` : ""}`)
  return `## Helpers
You can give work to other models with the task tool: set subagent_type to a helper's name and write a clear brief of its part. The helper also gets the gist of this conversation (the user's words, your replies, other helpers' reports) automatically, so don't repeat all of it; say what exactly is its part and what to hand back. Good uses: independent pieces of a bigger job (start up to ${s.parallel || 3} helpers at once, in one message), a second opinion on your plan, or an independent check of your finished work. Do small things yourself. The user approves each helper the first time it is used.
${s.budget ? s.budget + "\n" : ""}Prefer free and subscription helpers; paid ones spend the user's money.
${lines.join("\n")}`
}

// how much of an old tool result stays in the request (head + tail); the newest turns stay whole
const OLD_KEEP = 600
const FRESH_TURNS = 2

// Within the turn that runs now: every step sends all the results before it again, so their sum grows with the square
// of the steps. Above PILE characters the older ones go down to head and tail and the newest PILE_KEEP stay whole.
// In one go and for good: shrinking a little at each step would change the start of the request every time, and the
// provider's cheap cached price is only for a start that stays the same.
const PILE = 90_000
const PILE_KEEP = 30_000

function shrinkPile(msgs, from, shrunk, keep, pile, pileKeep) {
  const live = []
  for (let i = from; i < msgs.length; i++) for (const p of msgs[i]?.parts ?? []) {
    const st = p?.type === "tool" ? p.state : null
    if (p?.tool !== "skill" && st?.status === "completed" && typeof st.output === "string" && st.output.length > keep * 2 + 80) live.push(p)
  }
  const fresh = live.filter((p) => !shrunk.has(p.id))
  if (pile > 0 && fresh.reduce((n, p) => n + p.state.output.length, 0) > pile) {
    let size = 0
    for (let i = fresh.length - 1; i >= 0; i--) {
      size += fresh[i].state.output.length
      if (size > pileKeep && i < fresh.length - 1) shrunk.add(fresh[i].id)
    }
  }
  for (const p of live) if (shrunk.has(p.id)) p.state = { ...p.state, output: middleOut(p.state.output, keep, "an earlier result, run the call again if you need them") }
}

/** The limit for one command in ms; 0 leaves it to the model. */
const COMMAND_MINUTES = 10
function limitCommand(args, minutes) {
  const max = Number(minutes ?? COMMAND_MINUTES) * 60_000
  if (!(max > 0) || !args) return
  const asked = Number(args.timeout)
  args.timeout = asked > 0 ? Math.min(asked, max) : max
}

// Pictures travel inside the request as text. A task that looks at video frames sent every one of them again with
// each step, until the provider cut the request off and called it broken. Past the limit the oldest go, down to
// half of it at once: dropping one per step would change the start of the request, and its cached price, every time.
const IMAGES = 24
const IMAGE_CHARS = 9_000_000
const IMAGE_NOTE = "[An earlier picture was left out to keep the request small. Open the file again if you need it.]"

/** Half of an emoji (a string cut between its two units) makes the request invalid for strict JSON parsers. */
const whole = (t) => (typeof t.toWellFormed === "function" ? t.toWellFormed() : t.replace(/[\ud800-\udbff](?![\udc00-\udfff])|(?<![\ud800-\udbff])[\udc00-\udfff]/g, "\ufffd"))
const headOf = (t, n) => whole(t.slice(0, n))
const tailOf = (t, n) => (n > 0 ? whole(t.slice(-n)) : "")
const middleOut = (t, keep, what) => headOf(t, keep) + `\n[… ${t.length - keep * 2} characters of ${what} left out …]\n` + tailOf(t, keep)
function wholeDeep(v) {
  if (typeof v === "string") return whole(v)
  if (Array.isArray(v)) return v.map(wholeDeep)
  if (v && typeof v === "object") return Object.fromEntries(Object.entries(v).map(([k, x]) => [k, wholeDeep(x)]))
  return v
}

const isPicture = (f) => typeof f?.url === "string" && f.url.startsWith("data:") && /^(image|video|audio|application\/pdf)/.test(f.mime ?? "")

/** Leaves the newest pictures within the limits. [dropped] remembers the ones that went, so they stay gone. */
function trimPictures(msgs, dropped, maxCount, maxChars) {
  const all = []
  for (const m of msgs) for (const p of m?.parts ?? []) {
    if (p?.type === "file" && isPicture(p)) all.push({ key: p.id ?? p.url.slice(-64), size: p.url.length })
    else if (p?.type === "tool") (p.state?.attachments ?? []).forEach((a, i) => { if (isPicture(a)) all.push({ key: a.id ?? p.id + ":" + i, size: a.url.length }) })
  }
  const live = all.filter((x) => !dropped.has(x.key))
  const total = live.reduce((n, x) => n + x.size, 0)
  if (live.length > maxCount || total > maxChars) {
    let count = 0, size = 0
    for (let i = live.length - 1; i >= 0; i--) {
      count++; size += live[i].size
      // the newest one stays unless nothing at all may be sent
      if (maxCount === 0 || (count > 1 && (count > maxCount / 2 || size > maxChars / 2))) dropped.add(live[i].key)
    }
  }
  if (!dropped.size) return
  for (const m of msgs) {
    if (!Array.isArray(m?.parts)) continue
    m.parts = m.parts.map((p) => {
      if (p?.type === "file" && isPicture(p) && dropped.has(p.id ?? p.url.slice(-64)))
        return { id: p.id, messageID: p.messageID, sessionID: p.sessionID, type: "text", synthetic: true, text: IMAGE_NOTE }
      if (p?.type !== "tool" || !p.state?.attachments?.length) return p
      const left = p.state.attachments.filter((a, i) => !isPicture(a) || !dropped.has(a.id ?? p.id + ":" + i))
      return left.length === p.state.attachments.length ? p
        : { ...p, state: { ...p.state, attachments: left, output: (p.state.output ?? "") + "\n" + IMAGE_NOTE } }
    })
  }
}

const textSize = (msgs) => {
  let n = 0
  for (const m of msgs) for (const p of m?.parts ?? []) {
    if (p?.type === "text" || p?.type === "reasoning") n += p.text?.length ?? 0
    else if (p?.type === "tool") n += (p.state?.output?.length ?? 0) + JSON.stringify(p.state?.input ?? {}).length
  }
  return n
}

/**
 * Brings the chat under [cap] characters: the oldest long texts first, harder each round. The last message stays
 * whole, it is what you just asked; only a summary ([all]) may cut it too.
 */
function squeeze(msgs, cap, all) {
  for (const keep of [1500, 500, 150]) {
    let over = textSize(msgs) - cap
    for (let i = 0; i < msgs.length - (all ? 0 : 1) && over > 0; i++) {
      const m = msgs[i]
      if (!Array.isArray(m?.parts)) continue
      m.parts = m.parts.map((p) => {
        if (over <= 0) return p
        if ((p?.type === "text" || p?.type === "reasoning") && p.text?.length > keep * 2 + 80) {
          const text = middleOut(p.text, keep, "an earlier message"); over -= p.text.length - text.length
          return { ...p, text }
        }
        if (p?.type === "tool" && p.state?.status === "completed" && p.state.output?.length > keep * 2 + 80) {
          const out = middleOut(p.state.output, keep, "an earlier result"); over -= p.state.output.length - out.length
          return { ...p, state: { ...p.state, output: out } }
        }
        return p
      })
    }
    if (over <= 0) return
  }
}

/** The provider refused the request itself: too big, or cut off on the way so its JSON no longer parses. */
function refusedAsTooBig(e) {
  const m = String(e?.data?.message ?? "").toLowerCase(), code = e?.data?.statusCode
  if (e?.name === "ContextOverflowError" || code === 413) return true
  if (/tool|function/.test(m)) return false
  return /json|too large|too long|entity|payload|body|context|token|слишком|больш|превыш/.test(m) && (code === undefined || code === 400 || code === 422 || code >= 500)
}

// how much of the conversation a helper gets with its brief
const TEAM_CONTEXT = 6000

/** The parent chat in short: user and lead texts, helper reports; newest kept when it is too long. */
async function teamContext(client, sessionID) {
  if (!client?.session?.messages) return null
  const r = await client.session.messages({ path: { id: sessionID } })
  const list = Array.isArray(r) ? r : r?.data
  if (!Array.isArray(list)) return null
  const lines = []
  for (const m of list) {
    const who = m.info?.role === "user" ? "User" : "Lead"
    for (const p of m.parts ?? []) {
      if (p.type === "text" && !p.synthetic && p.text?.trim()) lines.push(`${who}: ${p.text.trim()}`)
      else if (p.type === "tool" && p.tool === "task" && p.state?.status === "completed") {
        const name = p.state.input?.subagent_type ?? "helper"
        lines.push(`Helper ${name} (${p.state.input?.description ?? "task"}) reported: ${String(p.state.output ?? "").trim().slice(0, 1200)}`)
      }
    }
  }
  let out = ""
  for (let i = lines.length - 1; i >= 0 && out.length < TEAM_CONTEXT; i--) out = lines[i].slice(0, 2000) + "\n\n" + out
  return out.trim() || null
}

// "Remember this?": the agent offers a fact about the user; the app shows it as a card and saves it
// only when the user taps Remember. Without the plugin package the rest still loads.
async function rememberTool() {
  try {
    const { tool } = await import("@opencode-ai/plugin")
    return {
      remember: tool({
        description: "Offer to remember a lasting fact about the user. The app shows it as a \"Remember this?\" card; it is saved only if the user taps Remember. Use it instead of writing memory yourself when the user did not ask you to remember.",
        args: {
          fact: tool.schema.string().describe("The fact, one short line in the user's language"),
          shelf: tool.schema.string().describe("Topic file name without .md: about-me, work, people, projects, ideas…"),
        },
        async execute() {
          return "Shown to the user as a card; it is saved only if they tap Remember. Don't mention it in your reply."
        },
      }),
    }
  } catch {
    return undefined
  }
}

export const Cl0udlyBrain = async ({ client } = {}) => {
  const calls = new Map() // sessionID -> Map(signature -> count)
  const dropped = new Map() // sessionID -> Set of pictures no longer sent
  const shrunk = new Map() // sessionID -> Set of results of the running turn already cut
  const sizes = new Map() // sessionID -> characters in the last request
  const summing = new Set() // chats whose next request is the summary of a compaction
  const caps = new Map() // sessionID -> { chars, step }: after a refusal as too big
  const tools = await rememberTool()
  return {
    ...(tools ? { tool: tools } : {}),
    config: async (config) => {
      // compaction on, with old tool output pruned, unless the user set it otherwise
      config.compaction = { auto: true, prune: true, ...(config.compaction ?? {}) }
    },

    // comes right before the summary's own messages go through the hook below
    "experimental.session.compacting": async (input) => { if (input?.sessionID) summing.add(input.sessionID) },

    "experimental.chat.messages.transform": async (_input, output) => {
      const s = settings()
      if (!Array.isArray(output?.messages)) return
      const msgs = output.messages
      const id = msgs.find((m) => m?.info?.sessionID)?.info.sessionID
      const cap = caps.get(id)
      // the turns to keep whole: from the user's last FRESH_TURNS messages on
      let users = 0, from = 0
      for (let i = msgs.length - 1; i >= 0; i--) {
        if (msgs[i]?.info?.role === "user" && ++users === FRESH_TURNS) { from = i; break }
      }
      const keep = Number(s.oldKeepChars ?? OLD_KEEP)
      if (s.shrinkOld !== false) for (let i = 0; i < from; i++) {
        for (const p of msgs[i]?.parts ?? []) {
          const st = p?.type === "tool" ? p.state : null
          if (!st || st.status !== "completed" || typeof st.output !== "string" || st.output.length <= keep * 2) continue
          // a copy, so the stored chat keeps the full text
          p.state = { ...st, output: middleOut(st.output, keep, "an earlier result") }
        }
      }
      if (s.shrinkOld !== false) {
        if (!shrunk.has(id)) shrunk.set(id, new Set())
        shrinkPile(msgs, from, shrunk.get(id), keep, Number(s.pile ?? PILE), Number(s.pileKeep ?? PILE_KEEP))
      }
      if (!dropped.has(id)) dropped.set(id, new Set())
      const hard = cap ? 2 ** (cap.step * 2) : 1 // a quarter of the pictures after each refusal
      trimPictures(msgs, dropped.get(id), Math.floor(Number(s.images ?? IMAGES) / hard), Number(s.imageChars ?? IMAGE_CHARS) / hard)
      if (cap) squeeze(msgs, cap.chars, summing.delete(id))
      else summing.delete(id)
      for (const m of msgs) {
        if (!Array.isArray(m?.parts)) continue
        m.parts = m.parts.map((p) => {
          if (p?.type === "text" || p?.type === "reasoning") { const t = whole(p.text ?? ""); return t === p.text ? p : { ...p, text: t } }
          if (p?.type !== "tool" || !p.state) return p
          const st = p.state
          return { ...p, state: { ...st, ...(typeof st.output === "string" ? { output: whole(st.output) } : {}), ...(st.input ? { input: wholeDeep(st.input) } : {}) } }
        })
      }
      sizes.set(id, textSize(msgs))
    },

    "experimental.chat.system.transform": async (_input, output) => {
      const s = settings()
      if (s.style === false) return
      output.system.push(STYLE)
      const h = helpersBlock(s)
      if (h) output.system.push(h)
      if (s.extra) output.system.push(String(s.extra))
    },

    "tool.execute.before": async (input, output) => {
      if (input?.tool === "bash" || input?.tool === "shell") return limitCommand(output?.args, settings().commandMinutes)
      if (input?.tool !== "task" || !output?.args || settings().teamContext === false) return
      try {
        const ctx = await teamContext(client, input.sessionID)
        if (ctx && typeof output.args.prompt === "string")
          output.args.prompt = `## The team so far\nYou are one of the helpers on a team led by the main agent. This is the conversation so far (the user, the lead, other helpers), newest last:\n\n${ctx}\n\n## Your part\n${output.args.prompt}`
      } catch {}
    },

    "tool.execute.after": async (input, output) => {
      if (typeof output?.output !== "string") return
      const s = settings()
      let note = ""

      // the same call again: nudge out of the loop (advisory, never blocks)
      const sig = input.tool + " " + JSON.stringify(sortKeys(input.args ?? {}))
      const seen = calls.get(input.sessionID) ?? new Map()
      calls.set(input.sessionID, seen)
      const n = (seen.get(sig) ?? 0) + 1
      seen.set(sig, n)
      if (seen.size > 400) seen.clear()
      if (n === 3 || n === 5 || n === 8)
        note += `\n\n[cl0udly] This is call number ${n} of ${input.tool} with exactly these arguments. Look at the earlier results and change the approach, or finish with what you have.`

      // OpenCode advises a larger timeout then, which the user's limit doesn't give
      if ((input.tool === "bash" || input.tool === "shell") && Number(s.commandMinutes ?? COMMAND_MINUTES) > 0 && output.output.slice(-600).includes("exceeding timeout"))
        note += `\n\n[cl0udly] The user limits one command to ${Number(s.commandMinutes ?? COMMAND_MINUTES)} min, a larger timeout won't help. If it needs longer, run it in the background with its output in a file and look at the file.`

      // a long result: head and tail stay, the whole text goes to a file
      const limit = Number(s.pruneChars ?? 8000)
      const text = output.output
      if (limit > 0 && text.length > limit && input.tool !== "read") {
        try {
          mkdirSync(spillDir, { recursive: true })
          const file = join(spillDir, `${input.sessionID}-${input.callID}.txt`)
          writeFileSync(file, text)
          const head = Math.floor(limit * 0.6), tail = Math.floor(limit * 0.3)
          output.output = headOf(text, head) +
            `\n\n[… ${text.length - head - tail} characters cut. The full output is in ${file}; read the lines you need from it (grep or read with an offset) …]\n\n` +
            tailOf(text, tail)
        } catch { /* the full text stays when the file can't be written */ }
      }
      if (note) output.output += note
    },

    event: async ({ event }) => {
      // a new message from the user starts the loop count over
      if (event?.type === "message.updated" && event.properties?.info?.role === "user") calls.delete(event.properties.info.sessionID)
      if (event?.type === "session.deleted") for (const m of [calls, dropped, shrunk, sizes, caps, summing]) m.delete(event.properties?.info?.id)
      // refused as too big: this chat's next requests are smaller, down to a floor, until it is compacted
      if (event?.type === "session.error" && refusedAsTooBig(event.properties?.error)) {
        const id = event.properties?.sessionID
        const step = (caps.get(id)?.step ?? 0) + 1
        if (id) caps.set(id, { step, chars: Math.max(12_000, Math.floor((sizes.get(id) ?? 200_000) * 0.55)) })
      }
      if (event?.type === "session.compacted") caps.delete(event.properties?.sessionID)
    },
  }
}

function sortKeys(v) {
  if (Array.isArray(v)) return v.map(sortKeys)
  if (v && typeof v === "object") return Object.fromEntries(Object.keys(v).sort().map((k) => [k, sortKeys(v[k])]))
  return v
}
