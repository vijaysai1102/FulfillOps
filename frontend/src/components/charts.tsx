import { useState, type ReactNode } from "react";
import { Bar, BarChart, CartesianGrid, LabelList, Legend, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { formatNumber } from "../lib/format";
import { DataTable } from "./DataTable";
import { Button, Empty, Panel } from "./ui";

const MAX_BAR_SIZE = 22;
const ROW_HEIGHT = 34;
const AXIS_TICK = { fill: "var(--ink-muted)", fontSize: 12 };
const TOOLTIP_STYLE = {
  background: "var(--surface)", border: "1px solid var(--line-strong)", borderRadius: 6, color: "var(--ink)", fontSize: 12,
};

interface Series<T> { key: keyof T & string; label: string; color: string }

/** Every chart offers its numbers as a table, so nothing depends on seeing color or on hovering. */
function ChartPanel<T extends object>({ title, rows, labelKey, labelHeader, series, height, children }: {
  title: string; rows: T[]; labelKey: keyof T & string; labelHeader: string; series: Series<T>[]; height: number;
  children: ReactNode;
}) {
  const [showTable, setShowTable] = useState(false);
  return (
    <Panel title={title} actions={rows.length > 0 && (
      <Button variant="ghost" aria-pressed={showTable} onClick={() => setShowTable(!showTable)}>{showTable ? "Show chart" : "Show table"}</Button>
    )}>
      {rows.length === 0 ? <Empty>No data for this period</Empty> : showTable ? (
        <DataTable caption={title} rows={rows} rowKey={(row) => String(row[labelKey])} columns={[
          { header: labelHeader, cell: (row) => String(row[labelKey]) },
          ...series.map((item) => ({ header: item.label, numeric: true, cell: (row: T) => formatNumber(Number(row[item.key])) })),
        ]} />
      ) : (
        <div className="p-3" style={{ height }} role="img" aria-label={`${title}. Use "Show table" for the values.`}>{children}</div>
      )}
    </Panel>
  );
}

/** One measure across categories: a single hue, with the value at the end of each bar. */
export function CategoryBars({ title, labelHeader, rows }:
  { title: string; labelHeader: string; rows: { label: string; count: number }[] }) {
  const height = rows.length * ROW_HEIGHT + 24;
  return (
    <ChartPanel title={title} rows={rows} labelKey="label" labelHeader={labelHeader} height={height}
      series={[{ key: "count", label: "Count", color: "var(--series-1)" }]}>
      <ResponsiveContainer>
        <BarChart data={rows} layout="vertical" margin={{ left: 4, right: 44, top: 0, bottom: 0 }}>
          <XAxis type="number" hide allowDecimals={false} />
          <YAxis type="category" dataKey="label" width={136} tick={AXIS_TICK} axisLine={{ stroke: "var(--line-strong)" }} tickLine={false} />
          <Tooltip contentStyle={TOOLTIP_STYLE} cursor={{ fill: "var(--surface-raised)" }} itemStyle={{ color: "var(--ink)" }} />
          <Bar dataKey="count" name="Count" fill="var(--series-1)" maxBarSize={MAX_BAR_SIZE} radius={[0, 4, 4, 0]} isAnimationActive={false}>
            <LabelList dataKey="count" position="right" fill="var(--ink)" fontSize={12} />
          </Bar>
        </BarChart>
      </ResponsiveContainer>
    </ChartPanel>
  );
}

const COLUMN_CHART_HEIGHT = 280;

export function SeriesColumns<T extends object>({ title, rows, labelKey, labelHeader, series }: {
  title: string; rows: T[]; labelKey: keyof T & string; labelHeader: string; series: Series<T>[];
}) {
  return (
    <ChartPanel title={title} rows={rows} labelKey={labelKey} labelHeader={labelHeader} series={series} height={COLUMN_CHART_HEIGHT}>
      <ResponsiveContainer>
        <BarChart data={rows} barGap={2} margin={{ left: 0, right: 8, top: 8, bottom: 0 }}>
          <CartesianGrid vertical={false} stroke="var(--grid)" />
          <XAxis dataKey={(row: T) => String(row[labelKey])} tick={AXIS_TICK} axisLine={{ stroke: "var(--line-strong)" }} tickLine={false} minTickGap={16} />
          <YAxis allowDecimals={false} width={48} tick={AXIS_TICK} axisLine={false} tickLine={false} tickFormatter={formatNumber} />
          <Tooltip contentStyle={TOOLTIP_STYLE} cursor={{ fill: "var(--surface-raised)" }} itemStyle={{ color: "var(--ink)" }}
            formatter={(value) => formatNumber(Number(value))} />
          <Legend itemSorter={null} formatter={(label) => <span style={{ color: "var(--ink-muted)" }}>{label}</span>} iconType="square" iconSize={10} />
          {series.map((item) => (
            <Bar key={item.key} dataKey={(row: T) => Number(row[item.key])} name={item.label} fill={item.color} maxBarSize={MAX_BAR_SIZE} isAnimationActive={false}
              radius={[4, 4, 0, 0]} />
          ))}
        </BarChart>
      </ResponsiveContainer>
    </ChartPanel>
  );
}
