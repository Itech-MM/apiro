# Apiro CLI

Import a project from your application's manifest, then look up and send its requests from the command line. The desktop app is not needed.

## Build and run

Needs Java 17 or later. From the repository root:

```
mvn -pl apiro-cli -am package -DskipTests
java -jar apiro-cli/target/apiro-cli-1.0-SNAPSHOT.jar help
```

To type `apiro` instead of the whole line:

Windows, in a file named `apiro.cmd` in a folder on your `PATH`:

```
@java -jar "C:\path\to\apiro-cli-1.0-SNAPSHOT.jar" %*
```

Linux and macOS:

```
alias apiro='java -jar /path/to/apiro-cli-1.0-SNAPSHOT.jar'
```

The examples below use `apiro` and are written for Windows Command Prompt. In PowerShell and Unix shells, put single quotes around any argument that contains `${...}`.

## Quick start

```
apiro import shop --from http://localhost:8080/apiro/manifest --token mytoken
apiro env add shop dev
apiro var set shop token -e dev --secret
apiro list shop
apiro show shop <request-id> -e dev
apiro send shop <request-id> -e dev --pretty
```

## Commands

| Command | Purpose |
|---|---|
| `import` | Create a project from a manifest |
| `update` | Import a project's manifest again |
| `projects` | Show the projects you can use by name |
| `add` | Register an existing project file under a name |
| `remove` | Remove a project name, keeping its file |
| `list` | List the environments, scenarios and requests of a project |
| `show` | Show the details of a request |
| `send` | Send one request |
| `env` | List, add and remove environments |
| `var` | List, set and remove variables |

Run `apiro help <command>` for the options of a command.

Where a command takes `<project>`, give a project name or the path of a `.apiro.json` file. `update` and `remove` take a name only.

## Projects

### Import

```
apiro import <name> --from <url or file> [--base-url <url>] [--token <token>]
```

| Option | Meaning |
|---|---|
| `--from` | Manifest address (`http` or `https`) or manifest file |
| `--base-url` | Value of the `baseUrl` variable. With an address, it defaults to its scheme, host and port. Set it yourself when importing from a file |
| `--token` | Access token, if the application asks for one. It is not saved |

A name has up to 64 letters, digits, `-` or `_`, starts with a letter or digit, and is unique ignoring case.

`import` never overwrites an existing project file.

### Update

```
apiro update <name> [--from <url or file>] [--base-url <url>] [--token <token>]
```

- Imports again from the saved source. `--from` replaces the saved source.
- Adds new requests and updates changed ones.
- Deletes no request. Those no longer in the code are listed and kept.
- Leaves requests with unsaved edits from the desktop app as they are.
- Needs `--token` every time, because the token is not saved.

### Register and remove

```
apiro projects [--json]
apiro add <name> <project-file>
apiro remove <name>
```

`add` registers a file where it is, for example one made with the desktop app. To use `update` on it, pass `--from` once. `remove` forgets the name and does not delete the file.

## Requests

### List

```
apiro list <project> [--json]
```

Shows each request's id, method and name. Commands take the id, because names can repeat.

### Show

```
apiro show <project> <request-id> [-e <environment>] [--json]
apiro show <project> <request-id> --body > body.json
```

Shows the method, URL, query parameters, headers, authorization and body as saved, then each variable and where its value comes from. Nothing is sent. Secret variables and credentials typed into authorization are hidden.

`--body` prints only a text body. Windows PowerShell may save redirected output as UTF-16, so use Command Prompt when you want to pass the file back to `send`.

### Send

```
apiro send <project> <request-id> [options]
```

| Option | Meaning |
|---|---|
| `-e`, `--env <name>` | Use the variables of this environment. There is no default |
| `--var <name=value>` | Set a variable for this send. Repeatable |
| `-i`, `--include` | Print the status and headers before the body |
| `--json` | Print the result as JSON |
| `--pretty` | Indent a JSON response body |
| `--fail` | Exit with 3 when the status is 400 or higher |
| `--allow-unresolved` | Send even when some variables have no value |
| `--dry-run` | Print the final request without sending it |

The response body goes to standard output. The status line and warnings go to the error stream, so the body can be piped or saved.

A dry run shows secret variables and authorization as `***`, and only warns about undefined variables.

### Change a request for one send

These changes are never saved.

| Option | Meaning |
|---|---|
| `--body <text>` | Replace the body |
| `--body-file <file>` | Replace the body with the content of a UTF-8 file |
| `--set <path=value>` | Set a JSON body field to text. Repeatable |
| `--set <path:=value>` | Set a field to a number, true, false, null, object or list |
| `--remove <path>` | Remove a JSON body field. Repeatable |
| `--query <name=value>` | Add or replace a query parameter, including a disabled one. Repeatable |
| `-H`, `--header <"Name: value">` | Add or replace a header. Repeatable |

```
apiro send shop <id> -e dev --set customer.name="John Smith" --set items[0].qty:=5
apiro send shop <id> -e dev --remove customer.note --query page=2 -H "X-Trace: 1"
apiro send shop <id> -e dev --body-file body.json --dry-run
```

- Use either `--body` / `--body-file` or `--set` / `--remove`, not both.
- `--body` and `--body-file` work on text bodies, `--set` and `--remove` on JSON bodies. A request without a body gets one.
- Form, multipart and binary bodies cannot be changed.
- For objects and lists, a body file avoids quoting trouble.

## Environments and variables

```
apiro env list <project> [--json]
apiro env add <project> <name>
apiro env remove <project> <environment>

apiro var list <project> [-e <environment> | --folder <folder>] [--json]
apiro var set <project> <name> [<value>] [-e <environment> | --folder <folder>] [--secret]
apiro var remove <project> <name> [-e <environment> | --folder <folder>]
```

Removing an environment also removes its variables and secrets.

Without `-e` or `--folder`, `set` and `remove` work on project variables, and `list` shows every variable.

Leave the value out to be asked for it. Put `--` before a value that starts with `-`.

Use a variable as `${name}` in a URL, parameter, header, authorization or body.

### Which value wins

From highest to lowest:

1. `--var` on `send`
2. Folder, the closest one first
3. Environment chosen with `-e`
4. Project

Imported path values such as `${id}` are defined empty on their folder, so set them with `--folder`:

```
apiro var set shop id 5 --folder Orders
```

Built-in values are generated when no variable has the name: `${$uuid}`, `${$timestamp}`, `${$isoTimestamp}`, `${$randomInt}`, `${$randomEmail}` and `${$randomString}`.

### Secrets

`--secret` is available for environment variables. The value is left out of the project file and is hidden by `var list` and `show`.

### Authorization

When the manifest declares authorization, `import` and `update` point it at variables. Save their values in an environment.

| Type | Variables |
|---|---|
| Bearer | `token` |
| Basic | `username`, `password` |
| API key | `apiKeyName`, `apiKey` |

When the manifest declares none, pass a header yourself:

```
apiro send shop <id> -e dev -H "Authorization: Bearer ${token}"
```

## Where files are kept

Projects created by `import` are stored in the `.apiro-cli` folder of your user folder, on every operating system. Set `APIRO_HOME` to use another folder.

```
.apiro-cli/
  projects.json
  projects/
    shop/
      shop.apiro.json
      .apiro/
        <project-id>.local.json
```

The `.apiro` folder holds secrets and other local data. **Secrets are stored as plain text.** Do not share or commit that folder.

The project files work in the desktop app too. Close a project there before changing it with the CLI, or the desktop app's auto-save can overwrite the change.

## Scripts

| Exit code | Meaning |
|---|---|
| 0 | Success. For `send`, a response was received |
| 1 | The command failed, for example the request could not be sent or the manifest could not be loaded |
| 2 | Wrong usage, unknown project, id or environment, or undefined variables |
| 3 | `send --fail` received status 400 or higher |

`--json` prints machine-readable output where a command offers it, without the banner.

| Setting | Effect |
|---|---|
| `--no-banner`, `-q`, `--quiet` | Do not print the start-up banner |
| `APIRO_BANNER=off` | The same, for every command |
| `NO_COLOR` | Print the banner without color |
| `APIRO_HOME` | Folder for the project list and imported projects |

## Not supported yet

- Running scenarios
- Changing form, multipart or binary bodies on `send`
- Saving a changed body into the project
- Reloading projects in the desktop app after the CLI changes them
