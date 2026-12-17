package main

import (
	"context"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestAllowed(t *testing.T) {
	for _, s := range []string{"http://example.org:8081", "http://localhost:8790/api/start", "http://localhost@remote:8081", "file:///tmp/test"} {
		if allowed(s) {
			t.Fatal(s)
		}
	}
	if !allowed("http://localhost:8081/products/{{id}}") {
		t.Fatal("local product")
	}
	if expand("{{id}}/{{seq}}", 7, 3) != "1/7" {
		t.Fatal("template")
	}
}
func TestReport(t *testing.T) {
	r := Run{Report: Report{Started: time.Now(), Codes: map[string]int{}, Active: 101}, hist: make([]int, 101)}
	for i := 1; i <= 100; i++ {
		if i > 95 {
			r.record("503", i)
		} else {
			r.record("200", i)
		}
	}
	r.record("", 0)
	s := r.snapshot()
	if s.P50 != 50 || s.P95 != 95 || s.P99 != 99 || s.Success != 95 || s.Count != 100 || s.Active != 0 || s.Series[0].Failed != 5 {
		t.Fatal(s)
	}
}
func TestCancel(t *testing.T) {
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	r := Run{Report: Report{Started: time.Now()}, config: Config{Seconds: 30, Workers: 2, Range: 1, Rate: 1}, cancel: cancel}
	r.execute(ctx)
	if r.State != "stopped" || r.Count != 0 {
		t.Fatal(r.Report)
	}
}
func TestGuard(t *testing.T) {
	handler := controller()
	for _, code := range []int{403, 400} {
		q := httptest.NewRequest("POST", "/api/start", strings.NewReader("{}"))
		if code == 400 {
			q.Header.Set("X-Loadlab", "1")
		}
		w := httptest.NewRecorder()
		handler(w, q)
		if w.Code != code {
			t.Fatal(w.Code)
		}
	}
}

func TestBodyTemplate(t *testing.T) {
	c := Config{Start: 101, Seed: 42, Range: 2, Body: `{"name":"{{product}}-{{index}}","quantity":{{rand:1:5}},"id":{{id}},"seq":{{seq}}}`}
	a, ok := c.render(3)
	b, _ := c.render(3)
	if !ok || a != b || !strings.Contains(a, "-103") || !strings.Contains(a, `"id":1,"seq":3`) {
		t.Fatal(a, b)
	}
	for _, s := range []string{`"{{typo}}"`, `{{rand:2:1}}`, `{{rand:-1:5}}`, `{"x":{{product}}}`} {
		c.Body = s
		if _, ok := c.render(1); ok {
			t.Fatal(s)
		}
	}
}

func TestRates(t *testing.T) {
	for _, rate := range []int{0, 10001, 50000} {
		c := Config{Method: "GET", Target: "http://localhost:8791/ok", Workers: 2, Rate: rate, Seconds: 1, Range: 1, Timeout: 1000, Limit: 10}
		if !c.valid() {
			t.Fatal(rate)
		}
		jobs := make(chan int, 11)
		ctx, cancel := context.WithTimeout(context.Background(), time.Second)
		dispatch(ctx, jobs, c)
		cancel()
		if len(jobs) != 10 {
			t.Fatal(rate, len(jobs))
		}
	}
}
func TestContainerRouting(t *testing.T) {
	t.Setenv("LOADLAB_CONTAINER", "1")
	t.Setenv("LOADLAB_COMMERCE", "1")
	for src, want := range map[string]string{"localhost:8791": "127.0.0.1:8791", "localhost:8081": "catalog-service:8081", "localhost:18083": "inventory-service:8083", "localhost:8080": "host.docker.internal:8080"} {
		if destination(src) != want {
			t.Fatal(src)
		}
	}
}

func TestCommerceMethods(t *testing.T) {
	c := Config{Method: "PUT", Target: "http://127.0.0.1:8083/inventory/{{index}}", Start: 21, Workers: 1, Range: 5, Timeout: 1000, Seconds: 1, Body: `{"quantity":20,"expectedQuantity":12}`}
	if !c.valid() || !c.hasBody() || c.targetAt(2) != "http://127.0.0.1:8083/inventory/22" {
		t.Fatal(c)
	}
	c.Body = ""
	if c.valid() {
		t.Fatal("empty PUT")
	}
	c.Method = "DELETE"
	if !c.valid() || c.hasBody() {
		t.Fatal(c)
	}
	c.Method = "GET"
	c.Target = "http://localhost:8082/orders/page?page={{id}}&size=20"
	if !c.valid() || c.targetAt(7) != "http://localhost:8082/orders/page?page=2&size=20" {
		t.Fatal(c)
	}
}
