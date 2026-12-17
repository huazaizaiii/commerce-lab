// Loopback-only fault test. Two modes share the same probe, timeout and transport.
package main

import (
	"io"
	"net/http"
	"os"
	"sync/atomic"
	"time"
)

func main() {
	failover := os.Args[1] == "standby"
	primary := "http://127.0.0.1:18384"
	standby := "http://127.0.0.1:18385"
	var switched atomic.Bool
	probe := http.Client{Timeout: 200 * time.Millisecond}
	go func() {
		for range time.Tick(100 * time.Millisecond) {
			r, err := probe.Get(primary + os.Args[2] + "1")
			healthy := err == nil && r.StatusCode == 200
			if err == nil {
				io.Copy(io.Discard, r.Body)
				r.Body.Close()
			}
			if !healthy && failover {
				switched.Store(true)
				return
			}
		}
	}()
	client := http.Client{Timeout: time.Second, Transport: &http.Transport{MaxIdleConnsPerHost: 32}}
	http.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != "GET" {
			w.WriteHeader(405)
			return
		}
		dest := primary
		if switched.Load() {
			dest = standby
		}
		reply, err := client.Get(dest + r.URL.Path)
		if err != nil {
			w.WriteHeader(503)
			return
		}
		defer reply.Body.Close()
		w.Header().Set("Content-Type", "application/json")
		w.Header().Set("X-Pairs-Upstream", dest)
		w.WriteHeader(reply.StatusCode)
		io.Copy(w, reply.Body)
	})
	panic(http.ListenAndServe("127.0.0.1:18381", nil))
}
