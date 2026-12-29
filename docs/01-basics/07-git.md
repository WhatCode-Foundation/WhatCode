# Git

Git in WhatCode is a panel in the editor's sidebar and a few screens behind it, for the folder you have open. It runs natively inside WhatCode (powered by Eclipse JGit), so all Git features work immediately out of the box without needing Termux or installing external binaries.

## Getting started

Open the sidebar in the editor and tap the **Git** icon, below **Run and terminal**. Just open any folder on your phone's storage—Git is ready immediately.

## The Git panel

For a folder that is not a repository yet, the panel offers **Create repository** and **Clone**. A clone needs an empty folder, shows its progress, and asks for a user name and password when the remote wants them.

For a repository, the top line holds the current branch (tap it to switch or make one), one button and **⋮**. The button does what the branch needs: **Fetch**, **Pull**, **Push**, **Sync** (pull, then push) or **Publish** for a branch that is not on a remote yet. **⋮** holds **Fetch**, **Pull…**, **Push…**, **Stash changes…**, **Undo last commit** and **Git settings**. **History graph**, just below, opens the [History tab](#the-git-screen). Under it:

- **Commit.** Write a message and tap **Commit**. The arrow beside it holds **Amend the last commit** (an empty message keeps the old one) **Add a sign-off line**, which adds `Signed-off-by`, and **Undo last commit**, which takes the newest commit off the branch and keeps its changes staged. When the optional [Assistant](../04-online-tools/02-assistant.md) is enabled, **Write message** generates a commit message from your staged changes (showing what will be sent first). With nothing staged, **Commit** offers to commit every change to tracked files.
- **The lists.** Changes are grouped as **Staged**, **Changes**, **Untracked** and, during a merge, **Conflicts**. Tap a file to see its differences, or use its row's buttons to **Stage**, **Unstage**, **Discard** (after asking, because discarded changes cannot be brought back) or **Delete**. **Stage all** and **Unstage all** are at the top of each list. The row menu also has **Open the file**, **History of this file**, **Add to .gitignore** and **Copy the path**.
- **Stash.** **Stash changes** puts the changes aside, new files included, and cleans the folder.
- **History and branches** opens the [Git screen](#the-git-screen).
- **Merge, rebase and cherry-pick.** When one of them stops, a bar at the top says which, with **Continue**, **Skip** where git has it, and **Abort**. **Settle the conflicts first, and stage those files** reminds you what is left.

**Pull…** chooses how other commits come in: **Merge (default)**, **Rebase** or **Fast-forward only**. **Push…** can also push with tags, and **Force push** uses a lease, so it refuses to overwrite commits you have not seen. It asks first.

When a push is refused because the remote has newer commits, **Pull and push** puts your commits on top of them and pushes again.

## The Git screen

The screen has four pages in its side bar: **Changes**, **History**, **Branches** and **Remotes**. The buttons above a page open what belongs to it, and **Back** returns to the page.

- **Changes** is the Git panel, with **Stashes** above it.
- **History** draws the commit graph. The button above it shows this branch or all, searches the messages and filters by author. **Edit commits** asks for the oldest commit to change and opens [the editor](#editing-commits). Tap a commit to see its details and changes. Tap its **⋮**, or hold it, for **Branch from here…**, **Reset to here…**, **Edit the commits after this…** ([Editing commits](#editing-commits)) and **More…**, with check out, cherry-pick, revert, tag, compare and copy. Branches and HEAD show as chips: hold one and drag it to another commit to move it. The checked-out branch asks how to reset, another branch is only pointed there, and a detached HEAD checks the commit out. **Reflog** above the list opens the reflog.
- **Branches** lists local and remote branches. Create, rename, delete, check out, and delete a branch on the remote too. **Tags** above the list opens the tags.
- **Remotes** adds, renames, removes and changes the address of remotes, and **Test the connection** asks the server whether the address answers. **Settings** and **Pull requests and CI** are above the list.
- **Stashes** lists them with **Apply**, **Pop**, **Branch from stash** and delete. **Apply (keep the stash)** leaves the stash where it is.
- **Tags** creates, pushes and deletes tags. A message makes an annotated tag. Deleting only touches this repository unless you also choose to remove the tag from the remote.
- **Reflog** lists where HEAD has been, so a lost commit can be found and checked out again.
- **Settings** holds the name and e-mail used on commits, the new-repository branch name, whether pull rebases, whether logins are remembered, and line endings. Global Git settings are saved in WhatCode's `.gitconfig`, and an empty field removes the setting.
- **Pull requests and CI** opens [Pull requests and CI](../04-online-tools/01-pull-requests-and-ci.md) for GitHub pull requests, GitLab merge requests and CI status.

## Editing commits

The list shows the commit you picked with **Edit commits** and everything newer, or the commits after the one whose menu you used, oldest first. Hold a commit and drag it, or use the arrows, to reorder. Tap its action to **Pick**, **Reword**, **Squash**, **Fixup** or **Drop** it, then tap **Apply**. A conflict stops the rebase; settle it and tap **Continue** in the Git panel. It needs a clean folder and a straight line of commits without merges, and also works for folders only Termux can open, using git in Termux. Right after an edit, **Undo** puts the branch back as it was.

## Differences

Tap a changed file, or a commit's file, to open its differences. A diff shows the changes in blocks (hunks), with the changed words marked inside a line.

- **Lines under each other, or side by side.** Side by side suits a wide screen. The default follows the screen's width.
- **Ignore whitespace** and **Lines of context** change how much is shown.
- **Stage** and **Unstage** work on a whole file or on one hunk, and **Discard** on a hunk asks first. Open the **Menu** for **Copy the patch**, **Blame**, **History of this file** and **Open the file**, which jumps to the line in the editor.
- Binary files, renamed files with no change and mode-only changes say so instead of showing text.
- **Restore** brings a file back from a commit.

## Settling conflicts

A file with conflict blocks opens in **Resolve conflicts**. Each block shows **Ours** and **Theirs**, and the common ancestor when you ask for it. Choose **Keep ours**, **Keep theirs**, **Both**, **Both, theirs first** or **Write it yourself** for each block, or **All ours** and **All theirs** for the whole file. A file that one side deleted offers **Keep** or **Delete it**. **Start over** brings the blocks back. When no blocks are left, **Mark as resolved** stages the file. Files that are too large, or are not text, can only keep one side; open them in the editor to settle them by hand.

## In the editor

While the terminal is on and connected and the open file belongs to a Git repository on your phone's storage, the editor marks lines that differ from the last commit with a thin bar beside the line number: **Added**, **Changed** or **Removed** since the last commit. Tap a bar to see the old lines, with **Revert** to put them back and **Whole file** to see the full differences. The bars follow your typing, and read again after a save, a commit or a checkout. **Compare with HEAD** and **Show the change at the cursor** in the **⋮** menu show the open file or current line against the last commit. Turn the bars off with **Editor change bars** in the Git screen's **Settings**.

## SSH remotes

For a remote with an SSH address, such as `git@github.com:name/project.git`, open **Settings > Tools > Git**. Under **SSH key**, pick a saved key or tap **Make a new Ed25519 key**, then **Copy the public key** and add it to your account on the server. Keys are shared with **Remote connections**, where you can import one.

A server is trusted the first time you connect. If it later shows a different identity, the connection is refused; **Forget saved servers** lets it be trusted again. Folders only Termux can open use Termux's own SSH keys instead.

## Settings and backup

**Settings > Tools > Git** sets how **Pull** works (**Merge**, **Rebase** or **Fast-forward only**), the lines of context, **Ignore whitespace**, the diff layout and **Change bars**. **Return to default** puts them back.

The choices that belong to WhatCode, which are how pull works, the lines of context, ignoring whitespace, the diff layout and the change bars, are part of [Import and export](../05-the-app/04-import-and-export.md) and [Settings sync](../05-the-app/08-settings-sync.md). Global `.gitconfig` identity values and saved hosting tokens stay on the phone.

## What it does not do

There is no submodule screen; the terminal is the way for anything these screens do not cover. For common issues, see [Troubleshooting](../07-reference/04-troubleshooting.md#problems-with-git).
