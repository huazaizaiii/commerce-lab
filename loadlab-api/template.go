package main

import (
	"encoding/json"
	"math/rand/v2"
	"regexp"
	"strconv"
	"strings"
)

var token = regexp.MustCompile(`\{\{([^{}]*)\}\}`)
var products = []string{"无线耳机", "机械键盘", "运动水杯", "桌面台灯", "帆布背包", "便携音箱", "咖啡杯", "无线鼠标"}

// Per-request PRNG keeps the preview reproducible regardless of worker order.
func (c Config) render(i int) (string, bool) {
	rng := rand.New(rand.NewPCG(uint64(c.Seed), uint64(i)))
	valid := true
	s := token.ReplaceAllStringFunc(c.Body, func(t string) string {
		key := t[2 : len(t)-2]
		switch key {
		case "id":
			return strconv.Itoa((i-1)%c.Range + 1)
		case "seq":
			return strconv.Itoa(i)
		case "index":
			return strconv.Itoa(max(c.Start, 1) + i - 1)
		case "product":
			return products[rng.IntN(len(products))]
		}
		parts := strings.Split(key, ":")
		if len(parts) == 3 && parts[0] == "rand" {
			lo, e1 := strconv.Atoi(parts[1])
			hi, e2 := strconv.Atoi(parts[2])
			if e1 == nil && e2 == nil && lo >= 0 && hi >= lo && hi <= 1000000000 {
				return strconv.Itoa(lo + rng.IntN(hi-lo+1))
			}
		}
		valid = false
		return ""
	})
	return s, valid && !strings.Contains(s, "{{") && json.Valid([]byte(s))
}
