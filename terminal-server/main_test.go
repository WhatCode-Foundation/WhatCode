package main

import (
	"os/exec"
	"os/signal"
	"regexp"
	"strconv"
	"syscall"
	"testing"
)

func TestProgramsStartedByTheServerDoNotIgnoreTheHangup(t *testing.T) {
	// As when the server is started with nohup.
	signal.Ignore(syscall.SIGHUP)
	defer signal.Reset(syscall.SIGHUP)
	catchHangup()
	out, err := exec.Command("cat", "/proc/self/status").Output()
	if err != nil {
		t.Fatal(err)
	}
	m := regexp.MustCompile(`SigIgn:\s+([0-9a-f]+)`).FindSubmatch(out)
	if m == nil {
		t.Fatalf("no SigIgn in %s", out)
	}
	ignored, err := strconv.ParseUint(string(m[1]), 16, 64)
	if err != nil || ignored&(1<<(syscall.SIGHUP-1)) != 0 {
		t.Fatalf("the hangup signal is ignored: %s (%v)", m[1], err)
	}
}
