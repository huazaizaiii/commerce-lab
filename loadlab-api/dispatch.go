package main

import (
	"context"
	"net"
	"os"
	"time"
)

// Zero rate bypasses the clock. The unbuffered channel keeps work bounded by workers.
func dispatch(ctx context.Context, jobs chan<- int, c Config) {
	var tick <-chan time.Time
	if c.Rate > 0 {
		ticker := time.NewTicker(10 * time.Millisecond)
		defer ticker.Stop()
		tick = ticker.C
	}
	// Split quotient and remainder to avoid multiplying large rates by duration.
	credit := 99
	sent := 0
	for batch := 0; c.Rate == 0 || batch < c.Seconds*100; batch++ {
		credit += c.Rate % 100
		quota := c.Rate/100 + credit/100
		credit %= 100
		for ; c.Rate == 0 || quota > 0; quota-- {
			if ctx.Err() != nil {
				return
			}
			select {
			case <-ctx.Done():
				return
			case jobs <- sent + 1:
				sent++
			}
			if sent == c.Limit {
				return
			}
		}
		select {
		case <-ctx.Done():
			return
		case <-tick:
		}
	}
}

func destination(addr string) string {
	if os.Getenv("LOADLAB_CONTAINER") != "1" {
		return addr
	}
	_, port, err := net.SplitHostPort(addr)
	if err != nil {
		return addr
	}
	if port == "8791" {
		return "127.0.0.1:8791"
	}
	if os.Getenv("LOADLAB_COMMERCE") == "1" {
		switch port {
		case "8081":
			return "catalog-service:8081"
		case "8082":
			return "order-service:8082"
		case "8083", "18083":
			return "inventory-service:8083"
		}
	}
	return net.JoinHostPort("host.docker.internal", port)
}
func dialLocal(ctx context.Context, network, addr string) (net.Conn, error) {
	return (&net.Dialer{}).DialContext(ctx, network, destination(addr))
}
