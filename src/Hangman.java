import java.io.IOException;
import java.util.Arrays;

public class Hangman {

	public static final char WILDCARD = '.';
	
	public static final boolean STUPID = false;

	public static void main(String[] args) throws IOException {
		Hangman hm;
		switch( args.length ) {
		case 0:
			hm = new Hangman("_".repeat(12), "");
			break;
		case 1:
			hm = new Hangman(startstring(args[0]), "");
			break;
		case 2:
			String s = args[1].toUpperCase();
			if( s.startsWith("-") ) {
				hm = new Hangman(startstring(args[0]), s.substring(1));
			} else {
				hm = new Hangman(startstring(args[0]), "");
				hm.firstguesses = s;
			}
			break;
		default:
			System.err.println("Usage: java Hangman [start [guessed]]");
			return;
		} 
		hm.run();
	}

	static String startstring(String arg) {
		try {
			int length = Integer.parseInt(arg);
			return "_".repeat(length);
		} catch( NumberFormatException nfe ) {
			return arg;
		}
	}
	
	final String start;
	int startletters = 0;
	String firstguesses = "";

	final Dict dict;
	final Memo memo = new Memo();
	
	Hangman(String start, String guessed) throws IOException {
		this.start = start;
		for( int i=0; i<guessed.length(); i++ ) {
			char c = guessed.charAt(i);
			if( c >= 'A' && c <= 'Z' ) {
				startletters |= 1 << (c - 'A');
			}
		}

		long t = System.nanoTime();
		dict = new Dict("words.txt", start.length());
		t = System.nanoTime() - t;
		System.err.println("Loaded " + dict.nwords + " words in " + (t/1_000_000) + " ms");
	}

	/**
	 * Common array for lists to process. In each long, the lower word is an index into the
	 * dictionary, and the upper word is the still unknown positions.
	 */
	private final long[] stack = new long[1_000_000];
	int stacktop;

	private void initWorklist() {
		int blanks = 0;
		for( int i=0; i<start.length(); i++ ) {
			char c = start.charAt(i);
			if( c >= 'A' && c <= 'Z' ) {
				startletters |= 1 << (c - 'A');
			} else {
				blanks |= 1 << i;
			}
		}
		stacktop = 0;
		wordloop:
			for( int i=0; i<dict.nwords; i++ ) {
				String w = dict.WORDS[i];
				for( int j=0; j<start.length(); j++ ) {
					char c = start.charAt(j);
					if( c >= 'A' && c <= 'Z' ) {
						if( w.charAt(j) != c ) {
							continue wordloop;
						}
					} else if( (startletters & (1 << (w.charAt(j) - 'A'))) != 0 ) {
						continue wordloop;
					}
				}
				stack[stacktop++] = i | ((long)blanks << 32);
			}
	}

	interface SplitCallback {
		boolean process(int startIdx, int endIdx);
	}

	private void splitBy(int letter, int startIdx, int endIdx, SplitCallback callback) {
		int count = endIdx - startIdx;
		for( int i=0; i<count; i++ ) {
			long prev = stack[startIdx+i];
			int answer = dict.PLACES[letter][(int)prev];
			stack[stacktop+i] = prev & ~((long)answer << 32);
		}
		Arrays.sort(stack, stacktop, stacktop+count);
		int oldstacktop = stacktop;
		stacktop += count;
		for( int i=stacktop-1; i>=oldstacktop; i-- ) {
			if( i == oldstacktop || ((stack[i] >>> 32) != (stack[i-1] >>> 32)) ) {
				if( !callback.process(i, stacktop) ) {
					stacktop = oldstacktop;
					return;
				}
				stacktop = i;
			}
		}
	}

	private static final int TACTIC_AUTO = 1;
	private static final int TACTIC_FREE = 2;
	private static final int TACTIC_ALMOSTFREE = 3;
	private static final int TACTIC_ONLY = 4;
	private static final int TACTIC_INIT = 5;
	private static final int TACTIC_BRUTEFORCE = 6;
	private static final int TACTIC_STUPID = 7;

	private class Decider implements SplitCallback {
		final int maxMisses;;
		final int startIdx, endIdx, oldblank, availableGuesses;
		final int missingOnce, missingMore;

		int worstAccepted;

		public boolean failed;
		public int tactic, letter, cost;
		public char lchar() { return (char)('A' + letter); }

		Decider(int startIdx, int endIdx, int availableGuesses, int maxMisses) {
			this.maxMisses = maxMisses;
			this.startIdx = startIdx;
			this.endIdx = endIdx;
			this.oldblank = (int)(stack[startIdx] >>> 32);
			int footprint = 0;
			int missingOnce = 0;
			int missingMore = 0;
			for( int i=startIdx; i<endIdx; i++ ) {
				int letters = dict.FOOTPRINTS[(int)stack[i]];
				footprint |= letters;
				int missing = ~letters;
				missingMore |= missing & missingOnce;
				missingOnce |= missing; 
			}
			this.missingOnce = missingOnce;
			this.missingMore = missingMore;
			this.availableGuesses = footprint & availableGuesses;
		}

		void decide() {
			if( endIdx <= startIdx+1 ) {
				letter = 0;
				tactic = 0;
				cost = 0;
				failed = false;
				return;
			}
			long key = availableGuesses | (stack[startIdx] << 32);
			int got = memo.lookup(key);
			if( got >= 0 )  {
				letter = got & 31;
				cost = (got >>> 5) & 31;
				tactic = (got >>> 10) & 15;
				failed = got >= (1 << 15); 
				if( cost > maxMisses || !failed )
					return;
			}
			
			cost = -1;
			failed = false;
			decideInner();
			int toPut = letter | (cost << 5) | (tactic << 10);
			if( failed ) toPut |= 1 << 15;
			memo.put(key, toPut);
		}

		private float decideInner() {
			int blanks = (int)(stack[startIdx] >>> 32);
			if( Integer.bitCount(blanks) == 1 ) {
				int pos = Integer.numberOfTrailingZeros(blanks);
				letter = dict.WORDS[(int)stack[startIdx]].charAt(pos) - 'A';
				tactic = TACTIC_ONLY;
				cost = endIdx - startIdx - 1;
				failed = false;
				return 0f;
			}

			int guessbits = availableGuesses & ~missingOnce;
			if( guessbits != 0 ) {
				if( maxMisses >= 0 ) {
					for( int i=0; i<26; i++ ) {
						if( (guessbits & (1 << i)) != 0 && sameAnswer(i) ) {
							return decideFixed(TACTIC_AUTO, i, 0);
						}
					}
				}
				return decideFixed(TACTIC_FREE, Integer.numberOfTrailingZeros(guessbits), 0);
			}

			guessbits = availableGuesses & ~missingMore;
			if( guessbits != 0 )
				return decideFixed(TACTIC_ALMOSTFREE, Integer.numberOfTrailingZeros(guessbits), 1);

			for( int i=0; i<firstguesses.length(); i++ ) {
				int letter = firstguesses.charAt(i) - 'A';
				if( (availableGuesses & (1 << letter)) != 0 )
					return decideFixed(TACTIC_INIT, letter, 1);
			}

			if( STUPID || maxMisses <= 0 )
				return decideFixed(TACTIC_STUPID, Integer.numberOfTrailingZeros(availableGuesses), 1);

			return decideByCost(availableGuesses);
		}

		private boolean sameAnswer(int letter) {
			int answer = dict.PLACES[letter][(int)stack[startIdx]];
			for( int i=startIdx+1; i<endIdx; i++ ) {
				if( dict.PLACES[letter][(int)stack[i]] != answer ) {
					return false;
				}
			}
			return true;
		}

		private float decideFixed(int tactic, int letter, int minCost) {
			this.tactic = tactic;
			this.letter = letter;
			if( minCost > maxMisses ) {
				cost = minCost;
				failed = true;
			} else {
				cost = costForGuess(letter, maxMisses);
				failed = cost > maxMisses;
				if( cost < minCost ) {
					dumpstate();
					System.err.println("MinCost = "+minCost+", maxMisses = "+maxMisses);
					processdump = true;
					costForGuess(letter, maxMisses);
					throw new RuntimeException("Huh?");
				}
			}
			return 0f;
		}
		
		private float decideByCost(int guesses) {
			letter = Integer.numberOfTrailingZeros(guesses);
			cost = maxMisses + 1;
			while( guesses != 0 ) {
				int nowletter = Integer.numberOfTrailingZeros(guesses);
				guesses &= ~(1 << nowletter);
				int nowcost = costForGuess(nowletter, cost-1);
				if( nowcost < cost ) {
					cost = nowcost;
					letter = nowletter;
				}
			}
			failed = cost > maxMisses;
			tactic = TACTIC_BRUTEFORCE;
			return 0f;
		}
		
		private int worstForThisLetter;
		private int nextAvailableGuesses;
		
		private int costForGuess(int letter, int worstAccepted) {
			this.worstAccepted = worstAccepted;
			worstForThisLetter = 0;
			nextAvailableGuesses = availableGuesses & ~(1 << letter);
			splitBy(letter, startIdx, endIdx, this);
			return worstForThisLetter;
		}
		
		@Override
		public boolean process(int subStartIdx, int subEndIdx) {
			int nowcost = (int)(stack[subStartIdx] >>> 32) == oldblank ? 1 : 0;
			if( subEndIdx > subStartIdx+1 ) {
				Decider subdecider = new Decider(subStartIdx, subEndIdx,
						nextAvailableGuesses, worstAccepted - nowcost);
				subdecider.decide();
				nowcost += subdecider.cost;
				if( processdump ) {
					System.err.print("["+nowcost+"]");
					subdecider.dumpstate();
				}
			}
			if( worstForThisLetter < nowcost ) {
				worstForThisLetter = nowcost;
				if( nowcost > worstAccepted )
					return false;
			}
			return true;
		}

		private boolean processdump;
		
		private void dumpstate() {
			System.err.println("Deciding betwen "+(endIdx-startIdx)+" words:");
			int stop = Math.min(endIdx, startIdx+20);
			for( int i=startIdx; i<stop; i++ ) {
				String word = dict.WORDS[(int)stack[i]];
				int blanks = (int)(stack[i] >>> 32);
				for( int j=0; j<word.length(); j++ ) {
					if( (blanks & (1 << j)) != 0 ) {
						System.err.print(Character.toLowerCase(word.charAt(j)));
					} else {
						System.err.print(word.charAt(j));
					}
				}
				System.err.println();
			}
			if( stop < endIdx ) {
				System.err.println("... and "+(endIdx-stop)+" more");
			}
			dumpLettermask("old blanks      ", oldblank);
			dumpLettermask("availableGuesses", availableGuesses);
			dumpLettermask("missingOnce     ", missingOnce);
			dumpLettermask("missingMore     ", missingMore);
			dumpLettermask("chosen letter   ", 1 << letter);
			System.err.println("Cost = "+cost+", tactic = "+tactic+", failed = "+failed);
		}
		
		private void dumpLettermask(String text, int bits) {
			System.err.print(text+": ");
			for( int i=0; i<26; i++ ) {
				if( (bits & (1 << i)) != 0 ) {
					System.err.print((char)('A'+i));
				} else {
					System.err.print(' ');
				}
			}
			System.err.println();
		}
	}

	int globalMaxMisses = 0;
	int maxFailsYet = -1;

	private void printStrategy(int indent, int startIdx, int endIdx,
			int availableGuesses, int autoGuesses, String misses) {
		StringBuilder line = new StringBuilder();
		for( int i=0; i<indent; i++ ) {
			line.append("  ");
		}
		wildcardized(line, startIdx, autoGuesses);
		if( !misses.isEmpty() )
			line.append(" -").append(misses);
		int word0 = (int)stack[startIdx];
		if( endIdx <= startIdx+1 ) {
			line.append(" ===> ").append(dict.WORDS[word0]);
			if( misses.length() > maxFailsYet ) {
				maxFailsYet = misses.length();
				System.err.println(line.toString());
			}
			System.out.println(line.toString());
			return;
		}
		line.append(" (").append(endIdx - startIdx).append(" matches)");

		line.append(':');
		int oldmemosize = memo.nentries;
		int maxMisses = globalMaxMisses - misses.length();
		Decider decider = new Decider(startIdx, endIdx, availableGuesses, maxMisses);
		decider.decide();
		while( decider.tactic == TACTIC_AUTO ) {
			availableGuesses &= ~(1 << decider.letter);
			line.append(" +").append(decider.lchar());
			autoGuesses |= 1 << decider.letter;
			long mask = ~((long)dict.PLACES[decider.letter][word0] << 32);
			for( int i=startIdx; i<endIdx; i++ ) {
				stack[i] &= mask;
			}
			decider = new Decider(startIdx, endIdx, availableGuesses, maxMisses);
			decider.decide();
		}
		availableGuesses &= ~(1 << decider.letter);
		char lchar = decider.lchar();
		
		line.append(" [");
		if( decider.failed ) line.append(">=");
		line.append(decider.cost);
		// line.append('/').append(decider.maxMissesx);
		line.append("]");
		if( memo.nentries > oldmemosize ) {
			line.append(" {").append(memo.nentries - oldmemosize).append("}");
		}
		line.append(" guess ").append(lchar).append(" (");
		switch(decider.tactic) {
		case TACTIC_STUPID:
			line.append("stupid)");
			break;
		case TACTIC_AUTO:
			line.append("auto)");
			break;
		case TACTIC_FREE:
			line.append("free)");
			break;
		case TACTIC_ALMOSTFREE:
			line.append("almost free)");
			break;
		case TACTIC_ONLY:
			line.append("singleton)");
			break;
		case TACTIC_INIT:
			line.append("hardcoded)");
			break;
		case TACTIC_BRUTEFORCE:
			line.append("chosen)");
			break;
		default:
			line.append(decider.tactic).append("??)");
			break;
		}
		System.out.println(line.toString());

		int autoGuesses_ = autoGuesses;
		int availableGuesses_ = availableGuesses;
		int oldblanks = (int)(stack[startIdx] >>> 32);
		splitBy(decider.letter, startIdx, endIdx, (start,stop) -> {
			String newmisses = misses;
			if( (int)(stack[start] >>> 32) == oldblanks ) {
				newmisses = newmisses + lchar;
			}
			printStrategy(indent+1, start, stop, availableGuesses_, autoGuesses_, newmisses);
			return true;
		});
	}

	private void wildcardized(StringBuilder line, int startIdx, int autoGuesses) {
		String w0 = dict.WORDS[(int)stack[startIdx]];
		int blanks = (int)(stack[startIdx] >>> 32);
		for( int i=0; i<w0.length(); i++ ) {
			if( (blanks & (1 << i)) != 0 ) {
				line.append(WILDCARD);
			} else {
				char c = w0.charAt(i);
				if( (autoGuesses & (1 << (c-'A'))) != 0 ) {
					c = Character.toLowerCase(c);
				}
				line.append(c);
			}
		}
	}

	private String initMisses() {
		if( startletters == 0 ) {
			return "";
		} else {
			StringBuilder missbuilder = new StringBuilder();
			int bits = startletters & ~dict.FOOTPRINTS[(int)stack[0]];
			for( int i=0; i<26; i++ ) {
				if( (bits & (1 << i)) != 0 ) {
					missbuilder.append((char)('A' + i));
				}
			}
			return missbuilder.toString();
		}
	}

	private void run() {
		initWorklist();
		int initAvailable = ((1<<26)-1) ^ startletters;
		for( globalMaxMisses = 1; globalMaxMisses < 25; globalMaxMisses++ ) {
			long nanos = System.nanoTime();
			Decider d = new Decider(0, stacktop, initAvailable ^ startletters, globalMaxMisses);
			d.decide();
			nanos = System.nanoTime() - nanos;
			System.err.println((d.failed ? "Failure" : "Success") +
					" with " + globalMaxMisses + " allowed misses in "+
					(nanos / 1_000_000) + " ms; " + memo.nentries + " entries memoized.");
			if( !d.failed ) {
				printStrategy(0, 0, stacktop, ((1<<26)-1) ^ startletters, 0, initMisses());
				break;
			}
		}
		System.err.println("After printing; " + memo.nentries + " entries memoized.");
	}

}
