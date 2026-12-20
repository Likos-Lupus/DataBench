# Live templates

DataBench reads personal templates from `databench/snippets.json` under the Minecraft instance
directory, next to `databench/settings.json`. The same templates are available in local and remote
workspaces. The configuration stays on the client. Inserting a snippet edits the document in a
single undo step. Commands run only through the normal game workflow.

## Create a template

Save this example as UTF-8 JSON. The array can contain both function and JSON templates.

```json
[
  {
    "prefix": "asplayer",
    "description": "Run a command as nearby players",
    "body": "execute as ${1:@a[distance=..8]} at @s run ${2:say hello}$0"
  },
  {
    "prefix": "initpoints",
    "description": "Define a scoreboard objective",
    "language": "mcfunction",
    "body": "scoreboard objectives add ${1:points} ${2:dummy}\n$0"
  },
  {
    "prefix": "ticktag",
    "language": "json",
    "body": "{\n  \"values\": [\"${1:demo:tick}\"]\n}$0"
  }
]
```

On a blank command line, type `asplayer` and invoke basic completion with Ctrl+Space. Select the
template with Enter or Tab. Type a selector over the first selection, press Tab and replace the
command. Shift+Tab returns to the preceding field. Tab after the last field moves to the final caret
and ends the session. A click, moving outside the active field, switching editors or an edit outside
the field cancels field navigation. While a field is active, automatic suggestions pause. Manual
completion remains available.

Personal templates replace a single prefix on its own line. Leading spaces or tabs are preserved and
applied to subsequent lines of a multiline template. The editor uses the document's line endings.
The prefix must have no command arguments or other content after it. The previous line cannot end in
a continuation backslash. Smart completion omits templates. For JSON, use an empty line or a prefix
at the insertion site and include any needed JSON punctuation in the body.

The built-in execute, schedule and scoreboard templates also support Tab navigation. They remain
available if the personal template file is missing or unreadable.

## Fields

| Syntax         | Behavior                                                                                     |
|----------------|----------------------------------------------------------------------------------------------|
| `${1:default}` | Select the supplied default text.                                                            |
| `$1` or `${1}` | Start with an empty field.                                                                   |
| `$0` or `${0}` | Set the final caret. If omitted, the caret moves to the end.                                 |
| `$$`           | Insert a literal dollar sign. Minecraft macros such as `$say $(message)` are also preserved. |

Use each field number once, from 1 through 32. Navigation follows numeric order, even when fields
appear in a different order in the text. Defaults occupy one line and cannot contain braces. Nested
fields, linked mirrors and executable expressions are unsupported.

## Limits and fallback

- Use a regular file of up to 256 KiB with at most 128 entries. Symlinked files are ignored.
- Prefixes start with an ASCII letter or underscore and may include ASCII digits, periods and
  hyphens. The limit is 64 characters. The first valid entry for each language and prefix wins.
- `language` defaults to `mcfunction`. Use `json` for JSON and pack metadata.
- `body` is required and allows up to 8,192 UTF-16 units. The optional `description`
  allows up to 200. An expanded template including indentation must fit 16,384 units.
- An invalid definition, unknown field or malformed placeholder skips just that entry. Malformed
  JSON, invalid UTF-8 and file-level limit violations disable personal templates until the file is
  corrected. Completion checks for changes on a worker when a personal template could apply. Reopen
  completion after saving edits to the file.
