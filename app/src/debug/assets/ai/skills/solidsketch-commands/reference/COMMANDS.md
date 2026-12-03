# Tool reference for solidsketch-commands (branch ai-agents-skills)

One line per turn. Keys in this order. Body names as listBodies shows them, or "last".
Status: [now] = in AiAgent.TOOLS today; [add] = Claude Code adds it on this branch (docs/ai/SKILLS-LOOP.md), with the
grammar (AiCommands.REGEX), the dictionary and a test. Until a tool exists the model answers {"cannot"}.

## A. Tools

| Tool | Keys | Status |
|---|---|---|
| createBox | w, d, h, x?, y?, z? | now |
| createCylinder | d, h, x?, y?, z? (axis Z) | now |
| createSphere | d, x?, y?, z? | now |
| move | body, dx, dy, dz | now |
| rotate | body, axis (x/y/z), deg | now |
| combine | op (union/subtract/intersect), target, with | now |
| shell | body, t | now |
| delete | body | now |
| listBodies | none | now |
| select | body | add |
| frame | body | add |
| undo | none | add |
| createPrism | sides (4/6/8), af (across flats), h, x?, y?, z? | now (corners on X) |
| chamfer | body, c, edges ("top", "bottom", "both"), deg (45; c 0 + deg 30 = hexagon 30° from Ø s) | now |
| fillet | body, r, edges | add |
| revolve | profile [[x,z],...], axis, deg, op (new/add/cut), target? | add |
| thread | body, d, pitch, length, from ("top"/"bottom"), hand ("r") | now (helical revolve of a 60° V, cut) |
| subtractKeep | target, with | now (subtract and keep the tool body, for tapping a nut) |
| twist | body, axis, turns | add |
| hexBolt | d, pitch, L, b, s, k, endChamfer, headChamfer, x?, y?, z? | now (macro: head + shank + chamfers + thread, exact; z = head face) |
| hexNut | d, pitch, s, m, hole, chamfer, x?, y?, z? | now (macro: hex + hole + both chamfers; tap it with subtractKeep) |

## B. Recipes

| Shape | Calls |
|---|---|
| plate a × b × t with hole d | createBox a,b,t → createCylinder d,t → combine subtract target box with cylinder |
| tube D/d × L | createCylinder D,L → createCylinder d,L+2 at z −1 → combine subtract |
| hollow box | createBox → shell t |
| hex bolt head s × k | createPrism sides 6, af s, h k |
| shank on the head | createCylinder d, L at z = head top → combine union |
| end chamfer | chamfer body c edges "top" deg 45 |
| thread M d × P, length b | thread body d pitch P length b from "top" hand "r" |
| nut s × m with hole | createPrism 6, af s, h m → createCylinder hole → combine subtract → chamfer c 0 "both" deg 30 |
| tapped nut | subtractKeep target nut with bolt |
| bolt M d × P × L, b, s, k + nut | hexBolt (values from the drawing) → hexNut at z → subtractKeep target nut with bolt |

## C. App side (not the model)
The body list with [last] and [selected] goes before each request; "20" → 20 and "createBox(...)" → createBox are
repaired once before an error; sizes above 1000 mm need the user's yes; the chat shows the answer, never raw JSON.
