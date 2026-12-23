// Prints a Markdown table of the measured JaCoCo coverage. Run after `mvnw verify`.
import { existsSync, readdirSync, readFileSync } from "node:fs";

const percent = (covered, missed) => (covered + missed === 0 ? "n/a" : `${((100 * covered) / (covered + missed)).toFixed(1)}%`);
const total = { lines: [0, 0], branches: [0, 0] };

console.log("| Module | Line coverage | Branch coverage |\n|---|---:|---:|");
for (const module of readdirSync(".")) {
  const report = `${module}/target/site/jacoco/jacoco.csv`;
  if (!existsSync(report)) continue;
  const [header, ...rows] = readFileSync(report, "utf8").trim().split("\n").map((line) => line.trim().split(","));
  const sum = (column) => rows.reduce((result, row) => result + Number(row[header.indexOf(column)]), 0);
  const lines = [sum("LINE_COVERED"), sum("LINE_MISSED")];
  const branches = [sum("BRANCH_COVERED"), sum("BRANCH_MISSED")];
  for (const index of [0, 1]) {
    total.lines[index] += lines[index];
    total.branches[index] += branches[index];
  }
  console.log(`| ${module} | ${percent(...lines)} | ${percent(...branches)} |`);
}
console.log(`| **All backend modules** | **${percent(...total.lines)}** | **${percent(...total.branches)}** |`);
