gitbucket-ci-plugin [![build](https://github.com/takezoe/gitbucket-ci-plugin/actions/workflows/build.yml/badge.svg)](https://github.com/takezoe/gitbucket-ci-plugin/actions/workflows/build.yml)
========
GitBucket plug-in that adds simple CI ability to GitBucket.

![Build results](gitbucket-ci-plugin_results.png)

![Build output](gitbucket-ci-plugin_output.png)

This plug-in allows repository owners to configure build command, and run them at following timing:

- Push commits to the default branch
- Create a new pull request
- Push additional commits to the pull request branch

### Skip and re-run by keywords

You can skip a build by including specific words in the commit message. Moreover you can also re-run the pull request build by adding a comment including specific words. These words can be set at the build settings.

### Variables in build script

In the build script, following environment variables are available:

- `CI` (true)
- `HOME` (root of the build directory)
- `CI_BUILD_DIR` (same as HOME)
- `CI_BUILD_NUMBER`
- `CI_BUILD_BRANCH`
- `CI_BUILD_TRIGGERED_BY` (account that triggered the build: pusher, PR opener or commenter)
- `CI_COMMIT_ID`
- `CI_COMMIT_SHORT_SHA` (first 7 characters of `CI_COMMIT_ID`)
- `CI_COMMIT_BEFORE_SHA` (previous commit on the branch, empty for a new branch or a PR-triggered build)
- `CI_COMMIT_MESSAGE`
- `CI_COMMIT_AUTHOR` (committer name)
- `CI_COMMIT_AUTHOR_EMAIL` (committer email)
- `CI_REPO_SLUG` ("owner/repo")
- `CI_PULL_REQUEST` (pull request id or "false")
- `CI_PULL_REQUEST_SLUG` ("owner/repo" or "")
- `CI_PULL_REQUEST_TITLE` (empty when not a pull request build)
- `CI_PULL_REQUEST_TARGET_BRANCH` (the PR's base branch, empty when not a pull request build)
- `CI_RELEASE_TAG` (the release tag for a release-triggered build, empty otherwise; see Fork customizations)
- `CI_RELEASE_NAME` (the release title for a release-triggered build, empty otherwise)
- `CI_SERVER_URL` (link back to this build's own page, empty if the GitBucket base URL isn't configured)

## Fork customizations (steveb85)

This fork adds the following on top of upstream gitbucket-ci-plugin 1.12.0 (from 1.12.1 onward):

### Per-repository switches

Trigger and permission switches are per repository in **Settings → Build** (no environment variables or restarts). The Build tab is grouped into three panels: **Build** (enable, script/file/docker, notifications, skip/run words), **When to build**, and **Administrator-only actions**.

**When to build:**

- **Build pull requests from forks** — upstream switch; when disabled (default), pull requests from forks do not automatically trigger builds.
- **Skip direct branch pushes** — pushing commits to a branch does not trigger a build by itself, except protected branches. Pushing to the branch of an open pull request still builds through the pull request (one test build), and merged pull requests still build. Leave unchecked for stock behaviour (every branch push builds, and same-repository PR branch pushes can trigger both a push build and a PR build).
- **Build on release** — creating a release from the Releases page or via `POST /api/v3/repos/:owner/:repo/releases` queues one build of the commit the tag points to:
  - `CI_BUILD_BRANCH` is the tag name and the build target links to `/tree/<tag>`;
  - `CI_RELEASE_TAG` and `CI_RELEASE_NAME` are set for the build, and `CI_COMMIT_BEFORE_SHA` is the tagged commit's first parent;
  - skip words are ignored (an explicit release always builds) and the user who created the release is the build author;
  - editing or deleting a release, and pushing tags, do not trigger builds;
  - release metadata is stored with the build result, so Restart and the CircleCI-compatible retry endpoint keep release-triggered build behaviour;
  - this is additive: existing push, PR and merge builds are unchanged.

**Administrator-only actions (site administrators):**
- **Restrict releases to site administrators** — only GitBucket administrators may create, edit or delete releases (and release assets) in the repository; non-admin requests are rejected before any change or build.
- **Restrict manual and API build triggers to site administrators** — only GitBucket administrators may run or restart builds from the Build page, or trigger/retry builds through the CircleCI-compatible API. Automatic pull request test builds, merged pull request builds and release builds are unaffected.

These restrictions apply per repository and are editable by repository owners (workflow guardrails, not a hard boundary against a non-admin owner).

### Branch protection enforced on merges

GitBucket 4.48 only disables the merge button in the merge guide; the web merge route and the API merge route do not enforce branch protection themselves. This fork checks branch protection before both routes merge a pull request:

- **Required status checks** — when the target branch has protection enabled with required contexts, every required context must be `success` on the pull request's head commit. Administrators must also pass the checks only when **Include administrators** is enabled.
- **Push restrictions** — when the target branch has **Restrict users for push** enabled, only listed users may merge into it. **Include administrators** applies the restriction to administrators too.
- The API merge route also requires write (developer) access to the repository; GitBucket 4.48's API merge route is `referrersOnly` and does not check write access itself.

So the protection model is: **branch protection = tests and who may land code on that branch** (required checks + push restrictions); **Build tab = deployments** (merge → sandpit, release → production) and the site-administrator guardrails for releases and manual/API triggers. A PR author can still close their own pull request; closing does not land code.

Reopening a pull request queues a fresh build, like opening it.

For the three-place pipeline (fork PR = no auto build, PR open and PR-branch updates = test builds, merged PR = sandpit build, release = production build): leave **Build pull requests from forks** unchecked, tick **Skip direct branch pushes**, tick **Build on release**, enable the site-administrator restrictions you need, and configure **Settings → Branches → Branch protection** on the integration branch (`staging` / `sandpit`): **Protect this branch**, **Require status checks to pass before merging** with context `gitbucket-ci`, optionally **Include administrators**, and **Restrict users for push** to control who can merge. The build file runs the checks when `CI_PULL_REQUEST` is set for a non-integration branch (exit non-zero on failure) and deploys only on the integration branch or a release tag.

### CD plugin release notification (1.13.5)

GitBucket 4.48 has no release hook, so this plugin's `CIReleaseController` handles release routes
when installed. Since `1.13.5`:

- Release-build queuing was moved to `CIReleaseTrigger`, and `CIReleaseListener` (attribute
  `gitbucket-ci-release-listener`, method `releaseCreated(owner, repository, tag, name, actor)`) is
  registered in the ServletContext on initialize/removed on shutdown.
- Creating a release calls `CIReleaseTrigger` directly and, when present, the CD plugin's optional
  `gitbucket-cd-release-listener` so CD release-triggered runs fire when CI owns the release routes.
- Symmetrically, the CD plugin's fallback release controller calls `gitbucket-ci-release-listener`
  when CD's release route wins, so CI's release build still queues regardless of plugin/JAR load
  order. Both orders were smoke-tested (CI loaded first and a higher-version CD test JAR loaded
  first): both CI release build and CD release run fired in each case.
- No compile-time dependency between the plugins is introduced; listener failures are logged and
  never break release creation.

### Faster clone and checkout

- When the `git` CLI is available, clone and checkout run as processes under the build deadline (a timeout kills them and logs `CLONE TIMEOUT` / `CHECKOUT TIMEOUT`); hosts without git fall back to JGit.
- The CLI clones from the plain repository path instead of a `file://` URI, with `--quiet --no-checkout`, then checks out the commit quietly. The build log records `clone complete in X ms` and `checkout complete in Y ms`.

### Off-thread build directory cleanup

- Trimming old workspaces (to the log only) and deleting expired build directories (beyond Max build history) run on a single `gitbucket-ci-cleanup` daemon thread after the build result and commit status are committed, so a build does not stay "Running" while thousands of files are removed.
- Expired history is deleted using each expired build's own build number.

### Web API

This plugin has [CircleCI  API v1.1](https://circleci.com/docs/api/v1-reference/) compatible Web API. Supported APIs are below:

- User (`GET /api/circleci/v1.1/me`)
- Recent Builds For a Single Project (`GET /api/circleci/v1.1/project/gitbucket/:owner/:repository`)
- Recent Builds For a Project Branch (`GET /api/circleci/v1.1/project/gitbucket/:owner/:repository/tree/:branch`)
- Single Build (`GET /api/circleci/v1.1/project/gitbucket/:owner/:repository/:buildNum`)
- Retry a Build (`POST /api/circleci/v1.1/project/gitbucket/:owner/:repository/:buildNum/retry`)
- Cancel a Build (`POST /api/circleci/v1.1/project/gitbucket/:owner/:repository/:buildNum/cancel`)
- Trigger a new Build (`POST /api/circleci/v1.1/project/gitbucket/:owner/:repository`)
- Trigger a new Build with a Branch (`POST /api/circleci/v1.1/project/gitbucket/:owner/:repository/tree/:branch`)

While CircleCI API takes the token via query string, in this plugin, `Authorization` header (application token or basic authentication) is available as same as other [GitBucket API](https://github.com/gitbucket/gitbucket/wiki/API-WebHook).

### Cautions

Note that you must not use this plug-in in public environment because it allows executing any commands on a GitBucket instance. It will be **a serious security hole**.

In addition, this plug-in is made to just experiment continuous integration on GitBucket easily without complex settings of webhook or Jenkins. It doesn't have flexibility and scalability, and also has a security issue which is mentioned above. Therefore, if you like it and would like to use for your project actually, we recommend to setup Jenkins or other CI tool and move to it.

## Compatibility

Plugin version | GitBucket version
:--------------|:--------------------
1.12.x         | 4.48.x -
1.11.x         | 4.35.x - 4.47.0 (verified)
1.10.x         | 4.34.x -
1.9.x          | 4.32.x -
1.8.x          | 4.31.x -
1.7.x          | 4.30.x -
1.6.x -        | 4.24.0 -
1.5.x -        | 4.23.1 -
1.4.x -        | 4.23.0
1.3.x -        | 4.19.x -
1.0.x - 1.2.x  | 4.17.x, 4.18.x

## Installation

Download jar file from [the release page](https://github.com/takezoe/gitbucket-ci-plugin/releases) and put into `GITBUCKET_HOME/plugins`.

## Build

Run `sbt assembly` and copy generated `/target/scala-2.13/gitbucket-ci-plugin-x.x.x.jar` to `~/.gitbucket/plugins/` (If the directory does not exist, create it by hand before copying the jar), or just run `sbt install`.

## Release Notes

### 1.11.0
- Update for GitBucket 4.35.0 compatibility

### 1.10.0
- Update for GitBucket 4.34.0 compatibility

### 1.9.1
- Run build after a pull request is merged

### 1.9.0
- Update for GitBucket 4.32.0 and Scala 2.13.0

### 1.8.1
- Bug fix

### 1.8.0
- Docker support

### 1.7.0
- Update for GitBucket 4.30.x

### 1.6.0
- Some CircleCI compatible Web API

### 1.5.0

- Build branches even other than the default branch
- Support the use of an arbitrary file in the git repository as a build script

### 1.4.0

- Max parallel builds and max stored history became configurable

### 1.3.0

- Update for Scalatra 2.6
- Fix skipping pull request build bug

### 1.2.0

- Build workspace browser
- Altered build directories location

### 1.1.0

- Skip build by commit message
- Re-run build by pull request comment
- Supply environment variables in build script

### 1.0.1

- Build status badge
- Fix pull request build bug

### 1.0.0

- First release
