import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { Figures } from "@/components/Figures";

const strong = (text: string) =>
  Array.from(
    render(<Figures text={text} />).container.querySelectorAll("strong"),
  ).map((s) => s.textContent);

describe("Figures", () => {
  it("highlightsTheNumbersInASentence", () => {
    expect(
      strong("About 1 in 2 single men under 35 have reached Silver."),
    ).toEqual(["1 in 2"]);
    expect(
      strong("Higher than about 99% of single men under 35 (SIPP)"),
    ).toEqual(["99%"]);
    expect(
      strong("$275,616 total · more debt than about 94% of singles under 35"),
    ).toEqual(["$275,616", "94%"]);
    expect(
      strong(
        "You spend $5,052/mo on the categories. The average is $2,296/mo.",
      ),
    ).toEqual(["$5,052/mo", "$2,296/mo"]);
    expect(strong("Your net worth is in the 68th percentile")).toEqual([
      "68th",
    ]);
  });

  it("highlightsAYearOrMoreButNotARate", () => {
    expect(strong("hold Legend with a year or more. Earn 7% a year.")).toEqual([
      "a year",
      "7%",
    ]);
  });

  it("highlightsFewerAndAll", () => {
    expect(strong("Fewer than 1 in 1,980 households hold Legend")).toEqual([
      "Fewer than 1 in 1,980",
    ]);
    expect(strong("About 60% of all U.S. households hold Bronze")).toEqual([
      "60%",
      "all",
    ]);
    expect(strong("1 in 5 of all households under 35")).toEqual([
      "1 in 5",
      "all",
    ]);
    // Only a group's "all", not the word anywhere.
    expect(strong("Pay off all of it")).toEqual([]);
  });

  it("leavesGroupAgesAlone", () => {
    // Ages describe the group; they aren't the stat.
    expect(strong("42% of couples 35–44 carry this")).toEqual(["42%"]);
    expect(strong("Higher than about 99% of singles under 35")).toEqual([
      "99%",
    ]);
  });

  it("keepsTheWholeSentence", () => {
    const text = "So did 61% of single men under 35";
    expect(render(<Figures text={text} />).container).toHaveTextContent(text);
  });

  it("takesTheColorOfItsBackground", () => {
    // On the dark Ranks banner the figures stay white, not ink.
    const { container } = render(
      <Figures
        text="About 1 in 5 couples have reached Gold."
        strongClassName="font-semibold text-white"
      />,
    );
    expect(container.querySelector("strong")).toHaveClass("text-white");
    expect(container.querySelector("strong")).not.toHaveClass("text-ink");
  });

  it("highlightsDurationsAndDates", () => {
    expect(
      strong("3 months of expenses in your emergency fund ($10,000)"),
    ).toEqual(["3 months", "$10,000"]);
    expect(strong("10 years of expenses saved")).toEqual(["10 years"]);
    expect(strong("No debt over 8% APR besides a mortgage")).toEqual([
      "No debt",
      "8% APR",
    ]);
    // The date, not the "Around" before it.
    expect(strong("Around May, 2027 on current pace")).toEqual(["May, 2027"]);
    expect(strong("Around Dec 8 on current pace")).toEqual(["Dec 8"]);
    expect(strong("Reach $15,000 by Oct 20, 2027")).toEqual([
      "$15,000",
      "Oct 20, 2027",
    ]);
    expect(strong("+$1,650/mo and -$1,200/mo")).toEqual([
      "+$1,650/mo",
      "-$1,200/mo",
    ]);
    // A lowercase "may" is a word, not a month.
    expect(strong("Your numbers may shift")).toEqual([]);
  });

  it("highlightsAYearAndDebtFree", () => {
    expect(strong("A year of expenses saved ($48,000)")).toEqual([
      "A year",
      "$48,000",
    ]);
    expect(
      strong(
        "No debt except a mortgage, or loans under 5% APR you could pay off today",
      ),
    ).toEqual(["No debt", "5% APR", "today"]);
    expect(strong("Accounts connected")).toEqual(["connected"]);
    // A rate isn't a duration.
    expect(strong("assumes 7% a year investment return")).toEqual(["7%"]);
  });
});
