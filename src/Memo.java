
public class Memo {

	public static final int DATABITS = 16;

	private static final int DATASHIFT = 64 - DATABITS;
	private static final long KEYMASK = (1L << DATASHIFT) - 1;

	public static final int SIZEBITS = 27;
	public static final int SIZE = 1 << SIZEBITS;
	public static final int MASK = SIZE - 1;

	private final long[] table = new long[SIZE];
	public int nentries = 0;

	public int lookup(long key) {
		long hash = hash64to64(key);

		int index = (int)hash & MASK;
		int step = (int)(hash >>> 32) | 1;

		while(true) {
			long entry = table[index];
			if( entry == 0 ) {
				return -1;
			}
			if( (entry & KEYMASK) == key ) {
				return (int)(entry >>> DATASHIFT);
			}
			index += step;
			index &= MASK;
		}
	}

	public void put(long key, int data) {
		if( nentries >= SIZE / 4 * 3) {
			throw new RuntimeException("Memo full");
		}

		if( (key & ~KEYMASK) != 0 ) {
			throw new IllegalArgumentException("Key "+Long.toHexString(key)+" too large");
		}
		if( data < 0 || data >= (1 << DATABITS) ) {
			throw new IllegalArgumentException("Data "+Integer.toHexString(data)+" out of range");
		}

		long hash = hash64to64(key);

		int index = (int)hash & MASK;
		int step = (int)(hash >>> 32) | 1;

		while(true) {
			long entry = table[index];
			if( entry == 0 ) {
				table[index] = (key & KEYMASK) | ((long)data << DATASHIFT);
				nentries++;
				return;
			}
			if( (entry & KEYMASK) == key ) {
				table[index] = (key & KEYMASK) | ((long)data << DATASHIFT);
				return;
			}
			index += step;
			index &= MASK;
		}
	}

	private static long hash64to64(long v) {
		v ^= v >>> 21;
		v *= 0xb3567b132d3b31dbL;
		v = Long.reverseBytes(v) ^ (v >>> 4);
		v *= 0xb3567b132d3b31dbL;
		return v ^ (v >> 21);
	}

}
