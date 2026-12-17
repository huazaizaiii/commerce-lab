import React from "react";
export default function PageFields({ target, onChange }) {
  const [base, query] = target.split("?");
  const params = new URLSearchParams(query);
  function field(key) {
    return {
      value: params.get(key) ?? "",
      onChange: (e) => {
        if (e.target.value || key === "size" || key === "page")
          params.set(key, e.target.value);
        else params.delete(key);
        onChange(
          base + "?" + params.toString().replaceAll("%7B%7Bid%7D%7D", "{{id}}"),
        );
      },
    };
  }
  const cycle = params.get("page") === "{{id}}";
  return (
    <>
      <div className="grid">
        <label>
          翻页方式
          <select
            value={cycle ? "{{id}}" : "1"}
            onChange={field("page").onChange}
          >
            <option value="{{id}}">循环翻页</option>
            <option value="1">固定页码</option>
          </select>
        </label>
        <label>
          每页条数
          <input type="number" min="1" max="100" required {...field("size")} />
        </label>
        {!cycle && (
          <label>
            页码
            <input type="number" min="1" required {...field("page")} />
          </label>
        )}
        <label>
          关键词
          <input {...field("keyword")} />
        </label>
        <label>
          状态
          <input {...field("state")} />
        </label>
        <label>
          排序字段
          <input {...field("sort")} />
        </label>
        <label>
          排序方向
          <select {...field("ascending")}>
            <option value="">默认降序</option>
            <option value="true">升序</option>
            <option value="false">降序</option>
          </select>
        </label>
      </div>
      {cycle && <p>页码从 1 循环到下方的 ID 循环上限。</p>}
    </>
  );
}
