import React, { useState, useEffect } from "react";
import { createRoot } from "react-dom/client";
import {
  Activity,
  SlidersHorizontal,
  Play,
  Square,
  Download,
  ChartSpline,
  Radio,
  Clock3,
} from "lucide-react";
import "./style.css";

import { presets, groupNames, defaultsFor } from "./presets.js";
import PageFields from "./PageFields.jsx";
const initial = {
  Start: 1,
  Seed: 42,
  Target: "http://127.0.0.1:8791/ok",
  Method: "GET",
  Workers: 50,
  Rate: 500,
  Seconds: 30,
  Limit: 0,
  Timeout: 3000,
  Range: 100,
  Body: '{"userId":{{id}},"productId":1,"quantity":1}',
};
const fields = [
  ["Workers", "并发上限", 1, 1000],
  ["Rate", "目标 RPS · 0 不限速", 0],
  ["Seconds", "持续时间 (s)", 1, 3600],
  ["Limit", "请求总数 · 0 不限", 0, 10000000],
  ["Timeout", "超时 (ms)", 10, 30000],
  ["Range", "ID 循环上限", 1, 100000000],
];
const states = {
  idle: "等待开始",
  running: "运行中",
  done: "已完成",
  stopped: "已停止",
};
async function request(action, body) {
  const res = await fetch(
    "/api/" + action,
    action === "status"
      ? {}
      : {
          method: "POST",
          headers: { "X-Loadlab": "1", "Content-Type": "application/json" },
          body: JSON.stringify(body),
        },
  );
  if (!res.ok) throw Error((await res.text()) || "后端连接失败");
  return res.json();
}
function Chart({ report: r }) {
  const end = Math.max(10, Math.ceil(r.Elapsed || 0), r.Series.length);
  const start = Math.max(0, end - 60);
  const series = Array.from(
    { length: Math.min(end, 60) },
    (_, i) => r.Series[start + i] || { Count: 0, Failed: 0 },
  );
  const max = Math.ceil(Math.max(4, ...series.map((p) => p.Count)) / 4) * 4;
  const width = 600 / series.length;
  return (
    <svg
      viewBox="0 0 660 226"
      role="img"
      aria-label="每秒请求数，绿色为成功，红色为失败"
    >
      {[0, 1, 2, 3, 4].map((i) => (
        <g key={i}>
          <text x="42" y={18 + i * 44} textAnchor="end">
            {max - (i * max) / 4}
          </text>
          <path
            d={`M50 ${14 + i * 44}H650`}
            stroke="#e4eaed"
            strokeDasharray="4 3"
          />
        </g>
      ))}
      {series.map(({ Count, Failed }, i) => (
        <g key={i} transform={`translate(${50 + width * i} 190) scale(1 -1)`}>
          <rect
            x="1"
            width={width - 2}
            height={(176 * (Count - Failed)) / max}
            fill="#19aa88"
          />
          <rect
            x="1"
            width={width - 2}
            y={(176 * (Count - Failed)) / max}
            height={(176 * Failed) / max}
            fill="#f06b55"
          />
          <title>
            {start + i}s · 成功 {Count - Failed} · 失败 {Failed}
          </title>
        </g>
      ))}
      {[0, 1, 2, 3, 4, 5].map((i) => (
        <text key={i} x={50 + 118 * i} y="214" textAnchor="middle">
          {start + Math.round((series.length * i) / 5)}s
        </text>
      ))}
      {!r.Count && (
        <text x="350" y="118" textAnchor="middle">
          开始测试后显示实时吞吐量
        </text>
      )}
    </svg>
  );
}
function Generator({ c, bind }) {
  const [result, update] = useState(null);
  const key = JSON.stringify(c);
  async function preview() {
    try {
      const rows = await request("preview", c);
      update({ key, rows });
    } catch (e) {
      update({ key, error: e.message });
    }
  }
  return (
    <>
      <label>
        JSON 请求体模板
        <textarea required {...bind("Body")} />
      </label>
      <div className="grid">
        <label>
          起始编号
          <input
            required
            type="number"
            min="1"
            max="1000000000"
            {...bind("Start")}
          />
        </label>
        <label>
          随机种子
          <input
            required
            type="number"
            min="0"
            max="2147483647"
            {...bind("Seed")}
          />
        </label>
      </div>
      <p>
        {
          "{{index}} 从起始编号递增，{{product}} 生成商品名，{{rand:1:5}} 生成 1 到 5 的整数。"
        }
      </p>
      <button type="button" className="preview" onClick={preview}>
        预览前 3 条 · 不写入
      </button>
      {result?.key === key &&
        (result.error ? (
          <p className="bad">{result.error}</p>
        ) : (
          result.rows.map((row, i) => (
            <pre key={i}>{JSON.stringify(row, null, 2)}</pre>
          ))
        ))}
      {c.Target.endsWith("/inventory") && (
        <p>请核对起始商品 ID 和库存端口，避免重复初始化。</p>
      )}
      {c.Target.endsWith("/orders") && (
        <p>商品 ID 从 1 循环到 ID 上限，请按实际商品范围调整。</p>
      )}
      {c.Rate > 0 && c.Limit > c.Rate * c.Seconds && (
        <p className="bad">
          当前时长最多发送 {c.Rate * c.Seconds} 条，请延长时间或提高速率。
        </p>
      )}
    </>
  );
}
function App() {
  const [c, set] = useState(initial),
    [r, show] = useState({ State: "idle", Codes: {}, Series: [] });
  const [online, connect] = useState(false),
    [error, warn] = useState(""),
    [busy, lock] = useState(false);
  const running = r.State === "running";
  useEffect(() => {
    let dead = false,
      timer;
    async function poll() {
      try {
        const data = await request("status");
        if (!dead) {
          show(data);
          connect(true);
          if (data.State === "running") set(data.Config);
        }
      } catch {
        if (!dead) connect(false);
      }
      if (!dead) timer = setTimeout(poll, 600);
    }
    if (!busy) poll();
    return () => {
      dead = true;
      clearTimeout(timer);
    };
  }, [busy]);
  async function submit(e) {
    e.preventDefault();
    if (!running && c.Method !== "GET") {
      const impact =
        c.Method === "DELETE"
          ? "删除记录，无法通过压测台撤销"
          : c.Method === "PUT"
            ? "覆盖现有数据"
            : "写入数据";
      if (
        !confirm(
          `${c.Method} ${c.Target}\n${scope}\n将${impact}。确认在测试环境执行？`,
        )
      )
        return;
    }
    lock(true);
    warn("");
    try {
      show(await request(running ? "stop" : "start", c));
    } catch (e) {
      warn(e.message);
    } finally {
      lock(false);
    }
  }
  const bind = (k) => ({
    value: c[k],
    onChange: (e) =>
      set({
        ...c,
        [k]:
          e.target.type === "number" && e.target.value !== ""
            ? +e.target.value
            : e.target.value,
      }),
  });
  const preset = presets.find(
    (p) =>
      p.Method === c.Method &&
      (p.Target === c.Target ||
        (p.Target.includes("/page?") &&
          p.Target.split("?")[0] === c.Target.split("?")[0])),
  );
  const cap = Math.min(
    c.Limit || Infinity,
    c.Rate ? c.Rate * c.Seconds : Infinity,
  );
  const scope =
    (Number.isFinite(cap)
      ? "最多 " + cap + " 次请求"
      : "不限条数，持续 " + c.Seconds + " 秒") +
    (c.Target.includes("{{index}}")
      ? "，ID 从 " +
        c.Start +
        (Number.isFinite(cap) ? " 到 " + (Number(c.Start) + cap - 1) : " 递增")
      : "");
  const count = r.Count || 0;
  function download() {
    const url = URL.createObjectURL(
      new Blob([JSON.stringify(r, null, 2)], { type: "application/json" }),
    );
    const a = document.createElement("a");
    a.href = url;
    a.download = "loadlab-" + Date.now() + ".json";
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }
  return (
    <>
      <header>
        <nav>
          <Activity className="logo" />
          <strong>LoadLab</strong>
          <span>API 压测台</span>
          <small className={online ? "good" : "bad"}>
            ●　{online ? "引擎在线" : "引擎离线"}
          </small>
        </nav>
      </header>
      <main>
        <form onSubmit={submit}>
          <h3>
            <SlidersHorizontal />
            请求配置
          </h3>
          <fieldset disabled={running || busy}>
            <label>
              快速选择
              <select
                value={preset?.label || ""}
                onChange={(e) => {
                  const p = presets.find((x) => x.label === e.target.value);
                  set({ ...initial, ...defaultsFor(p) });
                  warn("");
                }}
              >
                <option value="" disabled>
                  自定义接口
                </option>
                {groupNames.map((g) => (
                  <optgroup key={g} label={g}>
                    {presets
                      .filter((p) => p.group === g)
                      .map((p) => (
                        <option key={p.label} value={p.label}>
                          {p.Method} · {p.label}
                        </option>
                      ))}
                  </optgroup>
                ))}
              </select>
            </label>
            <label>
              目标地址
              <div className="url">
                <select
                  value={c.Method}
                  onChange={(e) => {
                    const Method = e.target.value;
                    set({
                      ...c,
                      Method,
                      ...(Method === "DELETE" || Method === "PUT"
                        ? { Limit: 1, Rate: 1, Workers: 1 }
                        : {}),
                    });
                  }}
                >
                  <option>GET</option>
                  <option>POST</option>
                  <option>PUT</option>
                  <option>DELETE</option>
                </select>
                <input type="url" required {...bind("Target")} />
              </div>
            </label>
            {(c.Method === "POST" || c.Method === "PUT") && (
              <Generator c={c} bind={bind} />
            )}
            {preset?.Target.includes("/page?") && (
              <PageFields
                target={c.Target}
                onChange={(Target) => set({ ...c, Target })}
              />
            )}
            {c.Method === "DELETE" && c.Target.includes("{{index}}") && (
              <label>
                起始编号
                <input
                  required
                  type="number"
                  min="1"
                  max="1000000000"
                  {...bind("Start")}
                />
              </label>
            )}
            {preset?.label === "修改库存" && (
              <p>
                请把 expectedQuantity 改成当前可用库存。编辑仓库等字段还需
                expectedVersion。
              </p>
            )}
            {(c.Method === "DELETE" || c.Method === "PUT") && (
              <p className="bad">
                {c.Method === "DELETE" ? "删除" : "修改"} · {scope}
              </p>
            )}
            <p>
              {c.Target.endsWith("8791/recovery")
                ? "模拟服务每 15 秒返回 3 秒的 HTTP 503。"
                : "仅限本机。{{id}} 循环取值，{{seq}} 逐次递增。"}
            </p>
            {c.Rate === 0 && (
              <p className="bad">
                不限速模式，每个并发任务完成后立即发送下一条。请留意目标服务负载。
              </p>
            )}
            <div className="grid">
              {fields.map(([k, name, min, max]) => (
                <label key={k}>
                  {name}
                  <input
                    type="number"
                    required
                    min={min}
                    max={max}
                    {...bind(k)}
                  />
                </label>
              ))}
            </div>
          </fieldset>
          {error && <p className="bad">{error}</p>}
          <button
            disabled={!online || busy}
            className={running ? "stop" : "start"}
          >
            {running ? (
              <>
                <Square />
                停止测试
              </>
            ) : (
              <>
                <Play />
                开始测试
              </>
            )}
          </button>
        </form>
        <article>
          <div className="line">
            <h2>运行概览</h2>
            <b>{states[r.State]}</b>
            <button disabled={!r.Config} onClick={download}>
              <Download />
              导出报告
            </button>
          </div>
          <div className="cards">
            {[
              ["总请求数", count.toLocaleString()],
              ["平均 RPS", r.Elapsed ? (count / r.Elapsed).toFixed(1) : "—"],
              [
                "成功率",
                count ? ((r.Success / count) * 100).toFixed(2) + "%" : "—",
              ],
              ["P95 延迟", count ? r.P95 + " ms" : "—"],
            ].map(([title, value]) => (
              <section key={title}>
                {title}
                <strong>{value}</strong>
              </section>
            ))}
          </div>
          <section>
            <h3>
              <ChartSpline />
              每秒请求数
              <small className="good">
                ● 成功　<span className="bad">● 失败</span>
              </small>
            </h3>
            <Chart report={r} />
            <footer>
              <Clock3 />
              {(r.Elapsed || 0).toFixed(1)} s　 ·　在途 {r.Active || 0}　
              ·　失败 {count - (r.Success || 0)}
            </footer>
          </section>
          <section>
            <h3>
              <Radio />
              响应明细
            </h3>
            <p>
              {r.Config
                ? r.Config.Method + " " + r.Config.Target
                : "暂无测试记录"}
            </p>
            <div className="details">
              {Object.entries(r.Codes).map(([k, v]) => (
                <span key={k} className={k.startsWith("2") ? "good" : "bad"}>
                  {k} × {v}
                </span>
              ))}
              {count > 0 && (
                <span>
                  P50 {r.P50} ms　 P99 {r.P99} ms
                </span>
              )}
            </div>
          </section>
        </article>
      </main>
    </>
  );
}
createRoot(document.getElementById("root")).render(<App />);
