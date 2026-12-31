package com.pocketphone;

import java.util.ArrayList;
import java.util.List;

// The rules of chess and nothing else. Square 0 is a1, 7 is h1, 63 is h8. White pieces are capitals.
final class ChessBoard {
	record Move(int from, int to, char promote) {
		String text() {
			return name(from) + name(to) + (promote == 0 ? "" : String.valueOf(promote));
		}

		private static String name(int square) {
			return "" + (char) ('a' + square % 8) + (char) ('1' + square / 8);
		}
	}

	private static final int[][] KNIGHT = {{1, 2}, {2, 1}, {2, -1}, {1, -2}, {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
	private static final int[][] STRAIGHT = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}, SLANT = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

	final char[] squares = new char[64];
	boolean white = true;
	// Castling still allowed: 1 white short, 2 white long, 4 black short, 8 black long.
	int castling;
	// The square a pawn just jumped over, or -1.
	int passed = -1;
	// Moves since the last capture or pawn move, for the fifty move rule.
	int quiet;

	ChessBoard() {
		this("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -");
	}

	ChessBoard(String fen) {
		String[] part = fen.split(" ");
		int rank = 7, file = 0;
		for (char c : part[0].toCharArray()) {
			if (c == '/') {
				rank--;
				file = 0;
			} else if (Character.isDigit(c)) file += c - '0';
			else squares[rank * 8 + file++] = c;
		}
		white = part[1].equals("w");
		for (int i = 0; i < 4; i++) if (part[2].indexOf("KQkq".charAt(i)) >= 0) castling |= 1 << i;
		if (!part[3].equals("-")) passed = (part[3].charAt(1) - '1') * 8 + part[3].charAt(0) - 'a';
	}

	private ChessBoard(ChessBoard other) {
		System.arraycopy(other.squares, 0, squares, 0, 64);
		white = other.white;
		castling = other.castling;
		passed = other.passed;
		quiet = other.quiet;
	}

	ChessBoard copy() {
		return new ChessBoard(this);
	}

	static boolean isWhite(char piece) {
		return piece >= 'A' && piece <= 'Z';
	}

	private boolean mine(char piece) {
		return piece != 0 && isWhite(piece) == white;
	}

	private char at(int file, int rank) {
		return file < 0 || file > 7 || rank < 0 || rank > 7 ? '?' : squares[rank * 8 + file];
	}

	private boolean attacked(int square, boolean byWhite) {
		int file = square % 8, rank = square / 8, behind = byWhite ? -1 : 1;
		char pawn = byWhite ? 'P' : 'p', knight = byWhite ? 'N' : 'n', king = byWhite ? 'K' : 'k',
				rook = byWhite ? 'R' : 'r', bishop = byWhite ? 'B' : 'b', queen = byWhite ? 'Q' : 'q';
		if (at(file - 1, rank + behind) == pawn || at(file + 1, rank + behind) == pawn) return true;
		for (int[] d : KNIGHT) if (at(file + d[0], rank + d[1]) == knight) return true;
		for (int[][] lines : new int[][][] {STRAIGHT, SLANT}) {
			char slider = lines == STRAIGHT ? rook : bishop;
			for (int[] d : lines) {
				if (at(file + d[0], rank + d[1]) == king) return true;
				for (int f = file + d[0], r = rank + d[1]; at(f, r) != '?'; f += d[0], r += d[1]) {
					char found = at(f, r);
					if (found == 0) continue;
					if (found == slider || found == queen) return true;
					break;
				}
			}
		}
		return false;
	}

	int king(boolean ofWhite) {
		for (int i = 0; i < 64; i++) if (squares[i] == (ofWhite ? 'K' : 'k')) return i;
		return -1;
	}

	boolean inCheck() {
		int square = king(white);
		return square >= 0 && attacked(square, !white);
	}

	// Every move the side to play may make.
	List<Move> moves() {
		List<Move> all = new ArrayList<>(), legal = new ArrayList<>();
		for (int from = 0; from < 64; from++) if (mine(squares[from])) pseudo(from, all);
		for (Move move : all) {
			ChessBoard after = copy();
			after.play(move);
			int square = after.king(white);
			if (square < 0 || !after.attacked(square, !white)) legal.add(move);
		}
		return legal;
	}

	private void add(List<Move> out, int from, int file, int rank) {
		char found = at(file, rank);
		if (found != '?' && !mine(found)) out.add(new Move(from, rank * 8 + file, (char) 0));
	}

	private void pawn(List<Move> out, int from, int to) {
		if (to / 8 != 0 && to / 8 != 7) out.add(new Move(from, to, (char) 0));
		else for (char p : new char[] {'q', 'r', 'b', 'n'}) out.add(new Move(from, to, p));
	}

	private void pseudo(int from, List<Move> out) {
		int file = from % 8, rank = from / 8;
		char kind = Character.toLowerCase(squares[from]);
		if (kind == 'p') {
			int ahead = white ? 1 : -1;
			if (at(file, rank + ahead) == 0) {
				pawn(out, from, from + 8 * ahead);
				if (rank == (white ? 1 : 6) && at(file, rank + 2 * ahead) == 0) pawn(out, from, from + 16 * ahead);
			}
			for (int side = -1; side <= 1; side += 2) {
				char found = at(file + side, rank + ahead);
				if (found == '?') continue;
				int to = (rank + ahead) * 8 + file + side;
				if (found != 0 && !mine(found) || found == 0 && to == passed) pawn(out, from, to);
			}
		} else if (kind == 'n') {
			for (int[] d : KNIGHT) add(out, from, file + d[0], rank + d[1]);
		} else if (kind == 'k') {
			for (int[][] lines : new int[][][] {STRAIGHT, SLANT}) for (int[] d : lines) add(out, from, file + d[0], rank + d[1]);
			castle(from, out);
		} else {
			if (kind != 'b') slide(from, STRAIGHT, out);
			if (kind != 'r') slide(from, SLANT, out);
		}
	}

	private void slide(int from, int[][] lines, List<Move> out) {
		for (int[] d : lines) {
			for (int f = from % 8 + d[0], r = from / 8 + d[1]; at(f, r) != '?'; f += d[0], r += d[1]) {
				add(out, from, f, r);
				if (at(f, r) != 0) break;
			}
		}
	}

	private void castle(int from, List<Move> out) {
		int home = white ? 4 : 60;
		if (from != home || attacked(home, !white)) return;
		char rook = white ? 'R' : 'r';
		if ((castling & (white ? 1 : 4)) != 0 && squares[home + 3] == rook && squares[home + 1] == 0 && squares[home + 2] == 0
				&& !attacked(home + 1, !white) && !attacked(home + 2, !white)) out.add(new Move(home, home + 2, (char) 0));
		if ((castling & (white ? 2 : 8)) != 0 && squares[home - 4] == rook && squares[home - 1] == 0 && squares[home - 2] == 0
				&& squares[home - 3] == 0 && !attacked(home - 1, !white) && !attacked(home - 2, !white)) out.add(new Move(home, home - 2, (char) 0));
	}

	// Whether the piece could ever go there, ignoring what is in the way. Used for premoves.
	boolean couldReach(int from, int to) {
		char piece = squares[from];
		if (piece == 0 || from == to) return false;
		int across = Math.abs(to % 8 - from % 8), up = to / 8 - from / 8, far = Math.abs(up);
		return switch (Character.toLowerCase(piece)) {
			case 'n' -> across * far == 2;
			case 'b' -> across == far;
			case 'r' -> across == 0 || far == 0;
			case 'q' -> across == far || across == 0 || far == 0;
			case 'k' -> across <= 1 && far <= 1 || far == 0 && across == 2 && from == (isWhite(piece) ? 4 : 60);
			default -> {
				int ahead = isWhite(piece) ? 1 : -1;
				yield up == ahead && across <= 1 || across == 0 && up == 2 * ahead && from / 8 == (isWhite(piece) ? 1 : 6);
			}
		};
	}

	// The move must be one of moves().
	void play(Move move) {
		char piece = squares[move.from];
		char kind = Character.toLowerCase(piece);
		quiet = kind == 'p' || squares[move.to] != 0 ? 0 : quiet + 1;
		// Taking in passing removes the pawn beside you.
		if (kind == 'p' && move.to == passed) squares[move.to + (white ? -8 : 8)] = 0;
		passed = kind == 'p' && Math.abs(move.to - move.from) == 16 ? (move.from + move.to) / 2 : -1;
		if (kind == 'k' && Math.abs(move.to - move.from) == 2) {
			boolean shortSide = move.to > move.from;
			int rook = shortSide ? move.from + 3 : move.from - 4;
			squares[(move.from + move.to) / 2] = squares[rook];
			squares[rook] = 0;
		}
		squares[move.to] = move.promote == 0 ? piece : white ? Character.toUpperCase(move.promote) : move.promote;
		squares[move.from] = 0;
		// Moving a king or rook, or losing a rook, gives up that castling.
		for (int square : new int[] {move.from, move.to}) {
			if (square == 4) castling &= ~3;
			if (square == 60) castling &= ~12;
			if (square == 7) castling &= ~1;
			if (square == 0) castling &= ~2;
			if (square == 63) castling &= ~4;
			if (square == 56) castling &= ~8;
		}
		white = !white;
	}

	Move find(String text) {
		for (Move move : moves()) if (move.text().equals(text)) return move;
		return null;
	}

	// Neither side has enough left to give checkmate: bare kings, or one knight or bishop.
	boolean bare() {
		int minor = 0;
		for (char piece : squares) {
			if (piece == 0 || piece == 'k' || piece == 'K') continue;
			if ("nbNB".indexOf(piece) < 0) return false;
			minor++;
		}
		return minor <= 1;
	}
}
