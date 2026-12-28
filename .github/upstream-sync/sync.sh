#!/usr/bin/env bash
#
# Merges upstream into this fork on a fixed branch and opens a pull request for it.
# Run by .github/workflows/fork-sync-upstream.yaml, see README.md in this directory.
#
#   sync.sh merge    Rebuild the sync branch from the default branch and merge upstream into it.
#   sync.sh publish  Commit regenerated API dumps, push the branch, and open or update the pull request.

set -euo pipefail

BASE_BRANCH=${BASE_BRANCH:-master}
SYNC_BRANCH=${SYNC_BRANCH:-upstream-sync}
UPSTREAM_REPO=${UPSTREAM_REPO:-jellyfin/jellyfin-sdk-kotlin}
UPSTREAM_BRANCH=${UPSTREAM_BRANCH:-master}
UPSTREAM_URL=${UPSTREAM_URL:-https://github.com/$UPSTREAM_REPO.git}

# The upstream commit this fork last synced to. Stored in a file rather than read from the history, because
# squashing a sync pull request drops upstream's commits from the history.
SYNCED_COMMIT_FILE=.github/upstream-sync/synced-commit

# State passed from merge to publish
STATE_DIR=${STATE_DIR:-${RUNNER_TEMP:-/tmp}/upstream-sync}

output() {
	echo "$1=$2"
	if [[ -n ${GITHUB_OUTPUT:-} ]]; then echo "$1=$2" >> "$GITHUB_OUTPUT"; fi
}

open_pull_request() {
	gh pr list --head "$SYNC_BRANCH" --base "$BASE_BRANCH" --state open --json number --jq '.[0].number // empty'
}

is_ancestor() {
	git merge-base --is-ancestor "$1" "$2"
}

merge_upstream() {
	rm -rf "$STATE_DIR"
	mkdir -p "$STATE_DIR"

	git fetch --quiet origin "+refs/heads/$BASE_BRANCH:refs/remotes/origin/$BASE_BRANCH"
	git fetch --quiet --no-tags "$UPSTREAM_URL" "+refs/heads/$UPSTREAM_BRANCH:refs/remotes/upstream/$UPSTREAM_BRANCH"
	local base upstream synced previous=
	base=$(git rev-parse "origin/$BASE_BRANCH")
	upstream=$(git rev-parse "upstream/$UPSTREAM_BRANCH")
	synced=$(git show "$base:$SYNCED_COMMIT_FILE")

	if is_ancestor "$upstream" "$synced" || is_ancestor "$upstream" "$base"; then
		echo "Already up to date with upstream."
		output changed false
		return
	fi

	if [[ -n $(git ls-remote --heads origin "refs/heads/$SYNC_BRANCH") ]]; then
		git fetch --quiet origin "+refs/heads/$SYNC_BRANCH:refs/remotes/origin/$SYNC_BRANCH"
		previous=$(git rev-parse "origin/$SYNC_BRANCH")

		# Starting over would give the same merge, and lose any conflicts resolved by hand since.
		if is_ancestor "$base" "$previous" && is_ancestor "$upstream" "$previous" && [[ -n $(open_pull_request) ]]; then
			echo "The open pull request already has the latest changes."
			output changed false
			return
		fi
	fi

	git checkout --quiet --no-track -B "$SYNC_BRANCH" "$base"

	# Tell git what is already merged, in case the last sync was squashed. This changes no files.
	if ! is_ancestor "$synced" HEAD; then
		git merge --quiet --strategy ours -m "Record that upstream is merged up to ${synced:0:8}" "$synced"
	fi

	git merge --no-commit --no-ff "$upstream" || true
	git rev-parse --quiet --verify MERGE_HEAD > /dev/null || { echo "::error::The merge could not start."; exit 1; }

	# The API dumps are generated, so take upstream's and let apiDump add this fork's changes again.
	# There is no task that generates the Android dump, so that one is left to be resolved by hand.
	local file
	while IFS= read -r file; do
		if [[ $file == */api/*.api && $file != */api/android/* ]] && git checkout --quiet --theirs -- "$file" 2> /dev/null; then
			git add -- "$file"
		fi
	done < <(git diff --name-only --diff-filter=U)

	git diff --name-only --diff-filter=U > "$STATE_DIR/conflicts"

	echo "$upstream" > "$SYNCED_COMMIT_FILE"
	# Conflicts are committed with their markers, so the pull request can be finished by editing the files.
	git add --all
	git commit --quiet --no-verify -m "Merge upstream ${upstream:0:8}"

	echo "$upstream" > "$STATE_DIR/upstream"
	echo "$synced" > "$STATE_DIR/synced"
	echo "$previous" > "$STATE_DIR/previous"
	output changed true
	output conflicts "$([[ -s $STATE_DIR/conflicts ]] && echo true || echo false)"
}

publish() {
	local upstream synced previous draft=false
	upstream=$(< "$STATE_DIR/upstream")
	synced=$(< "$STATE_DIR/synced")
	previous=$(< "$STATE_DIR/previous")

	git add --update -- '*.api'
	git diff --cached --quiet || git commit --quiet --no-verify -m "Update API dumps"

	local title="Sync with upstream ${upstream:0:8}"
	local body="$STATE_DIR/body.md"
	{
		echo "Merges [\`${synced:0:8}...${upstream:0:8}\`](https://github.com/$UPSTREAM_REPO/compare/$synced...$upstream) from $UPSTREAM_REPO."
		echo
		if [[ -s $STATE_DIR/conflicts ]]; then
			draft=true
			title="$title (has conflicts)"
			echo "**These files have conflicts to resolve.** They are committed with conflict markers, except for a file that one side deleted, which has none:"
			echo
			sed 's/.*/- `&`/' "$STATE_DIR/conflicts"
			echo
			echo "Push the fixes to \`$SYNC_BRANCH\`, then run \`./gradlew apiDump\` and commit the result."
			echo
		elif [[ ${API_DUMP_OUTCOME:-success} != success ]]; then
			draft=true
			title="$title (does not build)"
			echo "**The merge had no conflicts, but \`./gradlew apiDump\` failed**, so the code probably needs changes to work with upstream's. Push them to \`$SYNC_BRANCH\`, then run \`./gradlew apiDump\` and commit the result."
			echo
		fi
		echo "If this isn't merged before the next weekly run and either side has changed, the branch is rebuilt from \`$BASE_BRANCH\` and anything pushed to it is replaced."
		if [[ -n $previous ]]; then
			echo
			echo "Replaces the previous attempt, $previous."
		fi
	} > "$body"

	git push --force-with-lease="refs/heads/$SYNC_BRANCH:$previous" origin "HEAD:refs/heads/$SYNC_BRANCH"

	local number
	number=$(open_pull_request)
	if [[ -z $number ]]; then
		local flags=()
		if $draft; then flags+=(--draft); fi
		gh pr create --head "$SYNC_BRANCH" --base "$BASE_BRANCH" --title "$title" --body-file "$body" "${flags[@]}"
		return
	fi

	gh pr edit "$number" --title "$title" --body-file "$body"
	if $draft; then gh pr ready "$number" --undo; else gh pr ready "$number"; fi
}

case ${1:-} in
	merge) merge_upstream ;;
	publish) publish ;;
	*) echo "Usage: $0 merge|publish" >&2; exit 2 ;;
esac
