import { PeerTrack } from "@/components/PeerTrack";
import { showsMedian } from "@/features/reports/peer-figures";
import { text } from "@/features/reports/text";

/**
 * A percentile from 5C (net worth, income after tax) inside its section: the track with the dot
 * and, unless the group's median is $0, the median marker; the standing in words; and the typical
 * (median) amount. The track is drawn only; the words carry the figure.
 */
export function PeerFigure({
  percentile,
  median,
  words,
  typical,
}: {
  percentile: number;
  median: string | undefined;
  words: string;
  /** The median as text, already formatted ("Typical: $135,000"). */
  typical: (median: string) => string;
}) {
  const marked = showsMedian(median);
  return (
    <div className="flex flex-col gap-1.5">
      <PeerTrack
        position={percentile}
        median={marked}
        labels={{ you: text.peers.you, median: text.peers.median }}
        className="w-full max-w-md"
      />
      <p className="text-[15px]">{words}</p>
      {marked && <p className="text-sm text-ink/70">{typical(median)}</p>}
    </div>
  );
}
