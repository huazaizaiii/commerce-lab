package main

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"math"
	"net/http"
	"os"
	"sort"
	"strconv"
	"sync"
	"sync/atomic"
	"time"
)

type hit struct {
	ms     float64
	code   int
	source string
	bucket int
}

func main() {
	mode := os.Args[1]
	c, _ := strconv.Atoi(os.Args[2])
	sec, _ := strconv.ParseFloat(os.Args[3], 64)
	stage := os.Getenv("STAGE")
	client := http.Client{Timeout: 3 * time.Second, Transport: &http.Transport{MaxIdleConns: 1024, MaxIdleConnsPerHost: 1024, DisableCompression: true}}
	var seq atomic.Int64
	var wg sync.WaitGroup
	all := make([][]hit, c)
	start := time.Now()
	end := start.Add(time.Duration(sec * 1e9))
	for i := 0; i < c; i++ {
		wg.Add(1)
		go func(i int) {
			defer wg.Done()
			for {
				if time.Now().After(end) && len(all[i]) > 0 {
					break
				}
				n := int(seq.Add(1))
				method := "GET"
				path := "/products/page?page=10000&size=100"
				var body io.Reader
				switch mode {
				case "read":
					path = "/products/" + strconv.Itoa(1+n%1000)
				case "create":
					method = "POST"
					path = "/products"
				case "update":
					method = "PUT"
					path = "/products/" + strconv.Itoa(1+i)
				case "delete":
					method = "DELETE"
					path = "/products/" + strconv.Itoa(2000000+map[int]int{8: 0, 64: 30000, 160: 60000, 320: 100000}[c]+n)
				case "empty":
					path = "/products/page?page=20000&size=100"
				case "many":
					path = "/products/page?page=" + strconv.Itoa(9900+n%64) + "&size=100"
				case "price":
					path = "/products/page?page=1&size=100&sort=priceCents"
				}
				if method == "POST" || method == "PUT" {
					body = bytes.NewBufferString(fmt.Sprintf(`{"name":"Bench-%d","priceCents":%d}`, n, n))
				}
				req, _ := http.NewRequest(method, "http://127.0.0.1:18381"+path, body)
				req.Header.Set("Content-Type", "application/json")
				t := time.Now()
				res, e := client.Do(req)
				code := 0
				source := ""
				if e == nil {
					code = res.StatusCode
					source = res.Header.Get("X-Perf")
					b, err := io.ReadAll(res.Body)
					res.Body.Close()
					if err != nil {
						code = 0
					} else if code == 200 && method == "GET" && mode != "read" {
						if !bytes.Contains(b, []byte(`"total":1213254`)) || mode == "empty" && !bytes.Contains(b, []byte(`"items":[]`)) || mode != "empty" && bytes.Count(b, []byte(`"id":`)) != 100 {
							code = -1
						}
						if (mode == "page" || mode == "burst" || mode == "degrade") && !bytes.HasPrefix(b, []byte(`{"items":[{"id":213354,`)) {
							code = -1
						}
					}
				}
				all[i] = append(all[i], hit{time.Since(t).Seconds() * 1000, code, source, int(time.Since(start) / (250 * time.Millisecond))})
				if sec == 0 {
					break
				}
			}
		}(i)
	}
	wg.Wait()
	elapsed := time.Since(start).Seconds()
	var lat []float64
	sum := 0.
	codes := map[int]int{}
	sources := map[string]int{}
	bins := map[int]int{}
	for _, a := range all {
		for _, v := range a {
			codes[v.code]++
			sources[v.source]++
			if mode == "many" && v.source == "db" {
				bins[v.bucket]++
			}
			if v.code >= 200 && v.code < 300 && v.source != "stale" {
				lat = append(lat, v.ms)
				sum += v.ms
			}
		}
	}
	sort.Float64s(lat)
	ok := len(lat)
	pct := func(p float64) float64 {
		if ok == 0 {
			return 0
		}
		return lat[int(math.Ceil(float64(ok)*p))-1]
	}
	json.NewEncoder(os.Stdout).Encode(map[string]any{"db250": bins, "stage": stage, "mode": mode, "c": c, "sec": elapsed, "ok": ok, "n": seq.Load(), "codes": codes, "sources": sources, "qps": float64(ok) / elapsed, "avg": sum / math.Max(1, float64(ok)), "p50": pct(.5), "p95": pct(.95), "p99": pct(.99), "start": start.Format(time.RFC3339Nano)})
}
