/** The words on the rank banner (Ranks and How you compare). */
export const rankBannerText = {
  yourRank: "Your rank",
  howRare: "How rare you are",
  unranked: "Unranked",
  nextGoal: (rank: string, goal: string) => `Next: ${rank}, ${goal}`,
  progress: (rank: string) => `Progress toward ${rank}`,
};
