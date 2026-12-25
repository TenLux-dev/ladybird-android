# Upstream files kept for reference

The Limes docs overlay (from the `main` branch, commit 8a988f5) replaces a few files of the
upstream Ladybird tree at the root of this repository. The original upstream versions are kept
here so nothing is lost:

* `README.md` — upstream Ladybird's own README (the root `README.md` is the Limes docs README).
* `.github/FUNDING.yml` — upstream Ladybird funding links (root `.github/FUNDING.yml` is TenLux support).
* `.github/ISSUE_TEMPLATE/bug_report.yml`, `.github/ISSUE_TEMPLATE/config.yml` — upstream Ladybird
  issue templates (root has Limes-specific ones; `feature_request.yml` is Limes-only).
* `docs-repo.gitignore` — the original `.gitignore` of the docs repo (the root `.gitignore` is the
  upstream one with the docs-repo release-artifact ignores appended: `*.apk`, `*.tar.gz`, `*.zip`).

The rest of the upstream tree is unchanged apart from the Limes build patches and one deliberate
removal: on the `android` source branch **`.github/workflows/*` and `.github/actions.lock` are not
included** (the upstream CI and the old `patch-series.yml` are not part of this source snapshot;
the historical patch-series workflow remains in the docs repo `main` history). `CODEOWNERS`,
`actionlint` config and the other `.github` files are kept as upstream. `upstream/README.md` is the
original upstream README; the root `README.md` is the Limes one.
