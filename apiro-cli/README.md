# Apiro CLI

Look up and send your application's API requests from the command line.

New here, with no project yet? Start with [Create a project](#create-a-project).

## Contents

- [See your projects](#see-your-projects)
- [List requests](#list-requests)
- [Show a request](#show-a-request)
- [Send a request](#send-a-request)
- [Change a request before sending](#change-a-request-before-sending)
- [Preview without sending](#preview-without-sending)
- [Environments](#environments)
- [Variables](#variables)
- [Passwords, tokens and API keys](#passwords-tokens-and-api-keys)
- [Create a project](#create-a-project)
- [Update a project](#update-a-project)
- [Add or remove a project](#add-or-remove-a-project)
- [Use in scripts](#use-in-scripts)
- [Where your data is kept](#where-your-data-is-kept)
- [Troubleshooting](#troubleshooting)
- [Current limits](#current-limits)
- [All commands](#all-commands)

## Before you start

The examples use a project named `shop` with an environment named `dev`. Replace them with your own names, and `<request-id>` with an id from [`apiro list`](#list-requests).

The examples are written for Windows Command Prompt. In PowerShell, macOS or Linux shells, put single quotes around any part that contains `${...}`.

For help on any command:

```
apiro help
apiro help send
```

## See your projects

```
apiro projects
```

Shows each project's name and file. A project marked `(file not found)` was moved or deleted.

## List requests

```
apiro list shop
```

```
Project: shop (file version 5)

Environments
  dev

Scenarios
  (none)

Requests
  3f0c9a52-6d1e-4b7a-9c58-2a41e7d0b913  POST    Auth / login
  a84e21c7-0b5f-4e39-8d6a-7c92f1b3e504  GET     Orders / getOrder
```

Each request has an id. Use the id in other commands, because two requests can have the same name.

## Show a request

```
apiro show shop <request-id>
```

```
Auth / login
  Id:     3f0c9a52-6d1e-4b7a-9c58-2a41e7d0b913
  Method: POST
  URL:    ${baseUrl}/auth/login

Authorization (from project)
  None

Body (JSON, application/json)
{
  "login_name": "",
  "password": ""
}

Variables
  baseUrl  http://localhost:8080  from project
```

Nothing is sent. You see the request as saved, followed by each variable it uses and where the value comes from. A variable marked `(missing)` needs a value before you send.

| Command | Result |
|---|---|
| `apiro show shop <request-id> -e dev` | Includes the values from `dev` |
| `apiro show shop <request-id> --body` | Prints only the body |
| `apiro show shop <request-id> --body > body.json` | Saves the body to a file you can edit |
| `apiro show shop <request-id> --json` | Prints the details as JSON |

Secret values, and passwords or tokens typed into authorization, are hidden.

## Send a request

```
apiro send shop <request-id> -e dev
```

The response body is printed, with a status line showing the status, time and size. No environment is used unless you choose one with `-e`.

| Option | What it does |
|---|---|
| `-e`, `--env <name>` | Uses the values of this environment |
| `--pretty` | Indents a JSON response |
| `-i`, `--include` | Also prints the response headers |
| `--var <name=value>` | Sets a value for this send only. Repeat it for more |
| `--json` | Prints the whole result as JSON |
| `--fail` | Reports an error when the status is 400 or higher |
| `--allow-unresolved` | Sends even when some variables have no value |

To save a response to a file:

```
apiro send shop <request-id> -e dev --pretty > response.json
```

## Change a request before sending

These changes apply to one send only. Your project stays as it was.

### Query parameters and headers

```
apiro send shop <request-id> -e dev --query page=2 --query limit=10
apiro send shop <request-id> -e dev -H "X-Trace: 1"
```

`--query` and `-H` (or `--header`) add a value or replace the saved one. `--query` also turns on a parameter that is saved but switched off.

### Single fields of a JSON body

```
apiro send shop <request-id> -e dev --set customer.name="John Smith"
apiro send shop <request-id> -e dev --set items[0].qty:=5
apiro send shop <request-id> -e dev --remove customer.note
```

| Option | What it does |
|---|---|
| `--set path=value` | Sets a field to text |
| `--set path:=value` | Sets a field to a number, `true`, `false`, `null`, object or list |
| `--remove path` | Removes a field |

A path names a field, such as `customer.name` or `items[0].qty`. You can repeat these options.

### The whole body

The easiest way is to save the body, edit it, and send the file:

```
apiro show shop <request-id> --body > body.json
notepad body.json
apiro send shop <request-id> -e dev --body-file body.json
```

Save the file as UTF-8. In Windows PowerShell, `>` may save a different encoding, so use Command Prompt for the first line.

You can also type a short body directly with `--body`.

Use either `--body` / `--body-file`, or `--set` / `--remove`, not both.

## Preview without sending

Add `--dry-run` to see exactly what would be sent:

```
apiro send shop <request-id> -e dev --set qty:=5 --dry-run
```

Nothing is sent. Secrets and authorization are shown as `***`. Use it before requests that change or delete data.

## Environments

An environment is a named set of values, for example one for your test server and one for production.

| Command | What it does |
|---|---|
| `apiro env list shop` | Shows the environments |
| `apiro env add shop dev` | Adds an environment |
| `apiro env remove shop dev` | Removes it, with all its values and secrets |

Choose an environment with `-e` when you send:

```
apiro send shop <request-id> -e dev
```

## Variables

Write `${name}` in a URL, parameter, header, authorization or body, and give it a value with `var`.

```
apiro var set shop userId 5 -e dev
apiro var list shop
apiro var remove shop userId -e dev
```

Without `-e`, the value belongs to the whole project. Leave the value out to be asked for it:

```
apiro var set shop userId -e dev
```

If a value starts with `-`, put `--` before it:

```
apiro var set shop offset -e dev -- -5
```

Each environment can have its own server address:

```
apiro var set shop baseUrl https://test.example.com -e dev
```

### Folder values

A value can also belong to a folder:

```
apiro var set shop id 5 --folder Orders
```

Path values such as `${id}` in an imported project start empty on their folder, so set them this way. If a folder name appears twice, the command lists the ids to choose from.

### Which value is used

When a name has several values, the first of these wins:

1. `--var` on `send`
2. The folder closest to the request
3. The environment chosen with `-e`
4. The project

### Generated values

These create a new value on each send:

| Variable | Value |
|---|---|
| `${$uuid}` | A unique id |
| `${$timestamp}` | The current time as a number |
| `${$isoTimestamp}` | The current date and time as text |
| `${$randomInt}` | A random number |
| `${$randomEmail}` | A random email address |
| `${$randomString}` | Random text |

## Passwords, tokens and API keys

Save them as secrets in an environment. Leave the value out, so you can type it without it being shown or kept in your command history:

```
apiro var set shop token -e dev --secret
```

Secrets are hidden by `var list` and `show`. Only environment values can be secret.

If your application describes its authorization, imported requests already use these variables:

| Authorization | Variables to set |
|---|---|
| Bearer token | `token` |
| Basic | `username`, `password` |
| API key | `apiKeyName`, `apiKey` |

If your requests have no authorization, add the header when you send:

```
apiro send shop <request-id> -e dev -H "Authorization: Bearer ${token}"
```

You can use a secret in a body too:

```
apiro var set shop password -e dev --secret
apiro send shop <request-id> -e dev --set password=${password}
```

## Create a project

Apiro creates a project from your application's manifest, a description of its requests that the application provides.

From a running application:

```
apiro import shop --from http://localhost:8080/apiro/manifest
```

If the application asks for an access token, add `--token <token>`. The token is not saved.

From a manifest file:

```
apiro import shop --from shop-manifest.json --base-url http://localhost:8080
```

`--base-url` is the server address that requests are sent to. With a running application it is taken from the `--from` address, so you only need it if the address differs.

A project name has up to 64 letters, digits, `-` or `_`, and starts with a letter or digit. Upper and lower case count as the same name.

Next, [add an environment](#environments) and [list the requests](#list-requests).

## Update a project

When your application changes, import it again:

```
apiro update shop
```

Add `--token <token>` if the application asks for one.

- New requests are added and changed ones are updated.
- Nothing is deleted. Requests that no longer exist in the application are listed and kept.
- Requests with unsaved edits in the desktop app are left as they are.

To change where the project is imported from, or its server address:

```
apiro update shop --from http://localhost:9090/apiro/manifest
apiro update shop --base-url http://localhost:9090
```

## Add or remove a project

To use a project file you already have, such as one from the desktop app:

```
apiro add shop "C:\Projects\shop.apiro.json"
```

The file stays where it is. To update it later, pass `--from` the first time.

To remove a project from the list:

```
apiro remove shop
```

The project file is not deleted.

Most commands also accept the path of a project file in place of a name. `update` and `remove` need a name.

## Use in scripts

The response goes to standard output, and the status line and warnings go to the error output, so you can save or pipe the response alone.

| Exit code | Meaning |
|---|---|
| 0 | Success. For `send`, a response was received |
| 1 | The command failed, for example the server could not be reached |
| 2 | Something is wrong in the command, or a name, id or value is missing |
| 3 | With `--fail`, the status was 400 or higher |

```
apiro send shop <request-id> -e dev --fail -q
echo %ERRORLEVEL%
```

| Setting | Effect |
|---|---|
| `-q`, `--quiet` or `--no-banner` | Hides the start-up banner |
| `--json` | Prints JSON, without the banner |
| `APIRO_BANNER=off` | Hides the banner every time |
| `NO_COLOR` | Shows the banner without color |

## Where your data is kept

Projects you import are kept in the `.apiro-cli` folder inside your user folder, for example `C:\Users\you\.apiro-cli`. To use another folder, set `APIRO_HOME`.

Each project has a `.apiro` folder next to its file, which holds your secrets.

> **Secrets are stored as plain text.** Do not share the `.apiro` folder.

Project files also open in the desktop app. Close a project there before changing it with these commands, or the desktop app may overwrite your change.

## Troubleshooting

| Message or problem | What to do |
|---|---|
| `No project named ...` | Run `apiro projects` to check the name |
| `No request with id ...` | Run `apiro list <project>` and copy the id |
| `Undefined variables: ...` | Choose an environment with `-e`, or set the values |
| `secret ... has no value on this machine` | Set it with `apiro var set ... --secret` |
| The status is 401 or 403 | Check your token, and that the request sends it. Use `--dry-run` |
| A path value is empty in the URL | Set it with [`--folder`](#folder-values) |
| `A project file is already there` | Use the `apiro add` command shown in the message |
| The manifest cannot be loaded | Check that the application is running, and the address and token |

## Current limits

- Scenarios are listed but cannot be run.
- Form, multipart and file bodies cannot be changed when sending.
- Changed bodies cannot be saved into the project.

## All commands

| Command | What it does |
|---|---|
| `apiro projects` | Shows your projects |
| `apiro list <project>` | Lists requests |
| `apiro show <project> <request-id>` | Shows one request |
| `apiro send <project> <request-id>` | Sends one request |
| `apiro env list`, `add`, `remove` | Manages environments |
| `apiro var list`, `set`, `remove` | Manages variables |
| `apiro import <name> --from <source>` | Creates a project |
| `apiro update <name>` | Imports a project again |
| `apiro add <name> <file>` | Adds a project file |
| `apiro remove <name>` | Removes a project from the list |
| `apiro help <command>` | Shows help for a command |
