# Issue tracker: GitHub

Issues and specs for `Choco-emmm/campus-eats` live as GitHub issues. Use the `gh` CLI for all operations.
`gh` must be on `PATH` (user or machine scope); do not hardcode a personal install directory.

**PRs as a request surface: no.**

## Conventions

- **Create an issue**: write multi-line Markdown to a scratch file and pass `--body-file <path>` (`gh issue create --title "..." --body-file <path>`). Avoid bash heredocs on Windows PowerShell.
- **Read an issue**: `gh issue view <number> --json number,title,body,labels,comments`.
- **List open issues**: `gh issue list --state open --json number,title,body,labels,comments`.
- **Sub-issues**: `gh api --method POST repos/Choco-emmm/campus-eats/issues/<parent>/sub_issues -F sub_issue_id=<child-db-id>` (or `gh issue create --parent <parent>` on `gh` 2.94+). `<child-db-id>` is the numeric `.id` from `gh api repos/Choco-emmm/campus-eats/issues/<n> --jq .id`.
- **Blocking**: `gh api --method POST repos/Choco-emmm/campus-eats/issues/<child>/dependencies/blocked_by -F issue_id=<blocker-db-id>` (or `--blocked-by` on `gh` 2.94+).
- **Count open blockers**: `gh api repos/Choco-emmm/campus-eats/issues/<n> --jq .issue_dependencies_summary.blocked_by` (`0` means startable).
- **Comment**: `gh issue comment <number> --body-file <path>` (or `--body "..."` for one-liners).
- **Labels**: `gh issue edit <number> --add-label "..."` / `--remove-label "..."`.
- **Close**: post the resolution with `gh issue comment <number> ...`, then `gh issue close <number>`. (On an already-closed issue, `gh issue close --comment` silently drops the comment.)
- **Spec without sub-issues**: when a spec's `sub_issues_summary.total` is `0`, size it before acting. A small spec — no schema or domain change, and implementation needs no parallel branches — may be built straight from its Implementation Decisions and resolved by a PR that names the deviation from the ticket graph. Anything larger runs `/to-tickets` first.
- **Stacked PRs**: this repository auto-deletes head branches on merge; before merging a lower PR in a stack, repoint the next PR's base (`gh pr edit <next> --base master`) so GitHub does not auto-close it.
- **No silent OPEN after merge**: when code for an issue lands on master or a feature branch, the issue must reflect its real state. Verified work: comment the commit + verification, then `gh issue close`. Only device acceptance left: add the `pending-device-verify` label and comment the exact checks; never leave a merged issue looking untouched.

Verify `gh repo view --json nameWithOwner` before the first write of a session if unsure of the target repo.

## Wayfinding operations

Used by `/wayfinder`. The **map** is a single issue labelled `wayfinder:map`, with child sub-issues labelled `wayfinder:<type>` (`research` / `prototype` / `grilling` / `task`).

- **Frontier query**:
  `gh api --paginate repos/Choco-emmm/campus-eats/issues/<map>/sub_issues --jq '.[] | select(.state == "open" and (.assignees | length) == 0 and .issue_dependencies_summary.blocked_by == 0) | "#\(.number) \(.title)"'`
- **Claim** (quote `'@me'` so PowerShell does not splat it):
  `gh issue edit <n> --add-assignee '@me'`
- **Resolve**: comment the outcome on `<n>`, close `<n>`, and append a context pointer (gist + link) to the map's Decisions-so-far.
