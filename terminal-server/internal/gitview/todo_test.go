package gitview

import (
	"context"
	"encoding/base64"
	"os"
	"os/exec"
	"strings"
	"testing"
)

func TestRebaseTodo(t *testing.T) {
	g := New(os.Environ(), resolve, func(string, string, *exec.Cmd) func() { return func() {} }, noLive{})
	dir := t.TempDir()
	git := func(args ...string) string {
		cmd := exec.Command("git", append([]string{"-c", "user.name=a", "-c", "user.email=a@b"}, args...)...)
		cmd.Dir = dir
		out, err := cmd.CombinedOutput()
		if err != nil {
			t.Fatalf("git %v: %v %s", args, err, out)
		}
		return strings.TrimSpace(string(out))
	}
	git("init", "-q")
	git("config", "user.name", "a")
	git("config", "user.email", "a@b")
	for _, m := range []string{"one", "two", "three"} {
		git("commit", "-q", "--allow-empty", "-m", m)
	}
	base, two, three := git("rev-parse", "HEAD~2"), git("rev-parse", "HEAD~1"), git("rev-parse", "HEAD")
	word := base64.StdEncoding.EncodeToString([]byte("it's new\n"))
	todo := "pick " + three + "\npick " + two + "\nexec echo " + word + " | base64 -d | git commit --amend --allow-empty --cleanup=verbatim -F -\n"
	req := gitRequest{Cwd: dir, Args: []string{"rebase", "-i", "--keep-empty", base}, Todo: todo}
	if _, bad := g.runGit(context.Background(), req, nil); bad != nil {
		t.Fatal(bad)
	}
	if got := git("log", "--format=%s"); got != "it's new\nthree\none" {
		t.Fatalf("history is %q", got)
	}
	req.Todo = "exec rm -rf x\n"
	if _, bad := g.runGit(context.Background(), req, nil); bad == nil {
		t.Fatal("a list that runs a program was accepted")
	}
}
