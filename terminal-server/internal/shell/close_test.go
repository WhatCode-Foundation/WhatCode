package shell

import (
	"os"
	"regexp"
	"strconv"
	"strings"
	"syscall"
	"testing"
	"time"

	"whatcode/terminal-server/internal/wstest"
)

// gone is true once no process has this id, or only its unreaped entry is left.
func gone(pid int) bool {
	b, err := os.ReadFile("/proc/" + strconv.Itoa(pid) + "/stat")
	if err != nil {
		return true
	}
	_, rest, _ := strings.Cut(string(b), ") ")
	return strings.HasPrefix(rest, "Z")
}

// A command has its own process group, and may ignore the hangup the way nohup does.
func TestClosingASessionEndsEverythingStartedInIt(t *testing.T) {
	for name, end := range map[string]func(*Manager){
		"close":     func(m *Manager) { m.CloseSession("s", false) },
		"force":     func(m *Manager) { m.CloseSession("s", true) },
		"close all": func(m *Manager) { m.CloseAll() },
	} {
		t.Run(name, func(t *testing.T) {
			mgr, ts := testServer(t)
			c, _ := dial(t, ts, q("s", "&shell=/bin/bash"), nil)
			c.TypeText("sh -c 'trap \"\" HUP; exec sleep 60' & echo bg=$!.\n")
			bg := pidAfter(t, c, `bg=(\d+)\.`)
			c.TypeText("sh -c 'echo fg=$$.; trap \"\" HUP; exec sleep 60'\n")
			fg := pidAfter(t, c, `fg=(\d+)\.`)
			defer func() {
				_ = syscall.Kill(bg, syscall.SIGKILL)
				_ = syscall.Kill(fg, syscall.SIGKILL)
			}()

			end(mgr)
			deadline := time.Now().Add(4 * time.Second)
			for !(gone(bg) && gone(fg)) && time.Now().Before(deadline) {
				time.Sleep(20 * time.Millisecond)
			}
			if !gone(bg) || !gone(fg) {
				t.Fatalf("still running: background %v, foreground %v", !gone(bg), !gone(fg))
			}
		})
	}
}

// CloseAll is followed by the server exiting, so nothing may be left for later.
func TestCloseAllReturnsOnlyWhenTheProcessesAreKilled(t *testing.T) {
	mgr, ts := testServer(t)
	c, _ := dial(t, ts, q("s", "&shell=/bin/bash"), nil)
	c.TypeText("sh -c 'echo fg=$$.; trap \"\" HUP; exec sleep 60'\n")
	fg := pidAfter(t, c, `fg=(\d+)\.`)
	defer func() { _ = syscall.Kill(fg, syscall.SIGKILL) }()
	time.Sleep(200 * time.Millisecond)

	mgr.CloseAll()
	time.Sleep(50 * time.Millisecond)
	if !gone(fg) {
		t.Fatal("still running after CloseAll returned")
	}
}

// pidAfter reads the terminal until it has printed a process id where the pattern wants one.
func pidAfter(t *testing.T, c *wstest.Client, pattern string) int {
	t.Helper()
	re := regexp.MustCompile(pattern)
	deadline := time.Now().Add(8 * time.Second)
	for {
		if m := re.FindStringSubmatch(c.Got.String()); m != nil {
			pid, _ := strconv.Atoi(m[1])
			return pid
		}
		op, p, err := c.Next(time.Until(deadline))
		if err != nil {
			t.Fatalf("waiting for %s: %v; got %q", pattern, err, c.Got.String())
		}
		if op == wstest.OpBinary {
			c.Got.Write(p)
		}
	}
}
