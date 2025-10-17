import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

public class Dict {

	public static final int MAXWORDS = 80000;
	public final int nwords;

	public final String[] WORDS = new String[MAXWORDS];
	public final int[] FOOTPRINTS = new int[MAXWORDS];
	public final int[][] PLACES = new int[26][MAXWORDS]; 

	public Dict(String filename, int length) throws IOException {
		this(new BufferedReader(new FileReader(filename)), length);
	}

	public Dict(BufferedReader r, int length) throws IOException {
		int nwords = 0;
		wordloop:
			while (true) {
				String w = r.readLine();
				if (w == null) break;
				w = w.trim().toUpperCase();
				if( w.length() != length ) continue;
				int fp = 0;
				for( int[] p : PLACES )
					p[nwords] = 0;
				for (int i = 0; i < w.length(); i++) {
					char c = w.charAt(i);
					if( c < 'A' || c > 'Z' )
						continue wordloop;
					fp |= 1 << (c - 'A');
					PLACES[c - 'A'][nwords] |= 1 << i;
				}
				WORDS[nwords] = w;
				FOOTPRINTS[nwords] = fp;
				nwords++;
			}
		this.nwords = nwords;
	}
	
}
