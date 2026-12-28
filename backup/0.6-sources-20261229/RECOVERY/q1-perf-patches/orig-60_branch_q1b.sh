#!/usr/bin/env bash
cd /root/lb-q1 || exit 1
P=$(git rev-parse 0cfd3a75df9^)
echo "parent of first arrival port = $P"
git log -1 --format="%h %s" "$P" | cut -c1-120
git branch -f feat/vc50-q1b "$P"
git log -1 --format="vc50-q1b: %h %s" feat/vc50-q1b | cut -c1-120
echo "=== diff vs vc49-noextras-p4"
git diff --stat 6dd54850acf feat/vc50-q1b | tail -2
echo "=== diff q1b..q1 (should be arrival series only)"
git diff --stat feat/vc50-q1b feat/vc50-q1 | tail -14
echo "=== contains?"
git merge-base --is-ancestor 6dd54850acf feat/vc50-q1b && echo YES || echo NO
echo "=== commits on q1b vs base: $(git rev-list --count 6dd54850acf..feat/vc50-q1b)"
