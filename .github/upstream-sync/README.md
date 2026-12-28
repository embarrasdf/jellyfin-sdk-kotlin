# Syncing with upstream

The [Fork / Sync upstream](../workflows/fork-sync-upstream.yaml) workflow runs every Monday morning, and on demand from
the Actions tab. When `jellyfin/jellyfin-sdk-kotlin` has new commits on `master`, it merges them into this fork's code on
the `upstream-sync` branch and opens a pull request.

- If last week's pull request is still open, the branch is rebuilt from `master` and the same pull request is updated.
  Anything pushed to the branch is replaced, unless neither `master` nor upstream has changed since.
- API dumps are regenerated rather than merged, except `jellyfin-core/api/android`, which no task generates.
- Other conflicts are committed with their markers in a draft pull request that lists the files.
- The pull request can be merged with a merge commit or squashed. `synced-commit` records how far upstream has been
  merged, so the next run doesn't depend on the history.

If you merge upstream by hand, set `synced-commit` to the upstream commit you merged.

## Keeping conflicts rare

- Put new code in new files.
- Add dependencies that upstream doesn't have to `gradle/fork.versions.toml`, not `gradle/libs.versions.toml`.
- Don't change generated sources or upstream's workflows. Turn off workflows you don't want in the Actions tab.

## Setup

The workflow needs a GitHub App. The built-in token can't push upstream's changes to workflow files, and checks don't
start by themselves on pull requests it opens.

1. In the organization's settings, create a GitHub App with the webhook turned off and these repository permissions set
   to read and write: Contents, Pull requests, Workflows.
2. Generate a private key and install the app on this repository only.
3. In this repository's Actions settings, add the variable `UPSTREAM_SYNC_APP_CLIENT_ID` and the secret
   `UPSTREAM_SYNC_APP_PRIVATE_KEY`, holding the whole `.pem` file.
4. Enable workflows in the Actions tab, and enable this one if it is listed as disabled.

GitHub turns off scheduled workflows in a public repository after 60 days without activity.
