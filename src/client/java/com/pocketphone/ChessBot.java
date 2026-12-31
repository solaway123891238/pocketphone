package com.pocketphone;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

// A computer opponent. It looks a few moves ahead and prefers material and the middle of the board.
final class ChessBot {
	static final String NAME = "Chess Bot";
	static final String[] LEVELS = {"Easy", "Medium", "Hard"};
	private static final int WIN = 100000;
	private static final Random RANDOM = new Random();

	private static int worth(char piece) {
		return switch (Character.toLowerCase(piece)) {
			case 'p' -> 100;
			case 'n' -> 320;
			case 'b' -> 330;
			case 'r' -> 500;
			case 'q' -> 900;
			default -> 0;
		};
	}

	// How good the board is for the side to move.
	private static int score(ChessBoard board) {
		int total = 0;
		for (int i = 0; i < 64; i++) {
			char piece = board.squares[i];
			if (piece == 0) continue;
			char kind = Character.toLowerCase(piece);
			boolean white = ChessBoard.isWhite(piece);
			int file = i % 8, rank = white ? i / 8 : 7 - i / 8;
			int middle = 6 - (Math.abs(2 * file - 7) + Math.abs(2 * (i / 8) - 7)) / 2;
			int value = worth(piece) + switch (kind) {
				case 'p' -> (rank - 1) * 8 + middle * 3;
				case 'n', 'b' -> middle * 8 - (rank == 0 ? 15 : 0);
				case 'q' -> middle * 2;
				case 'k' -> rank == 0 && (file <= 2 || file >= 6) ? 30 : -rank * 8;
				default -> rank == 6 ? 20 : 0;
			};
			total += white ? value : -value;
		}
		return board.white ? total : -total;
	}

	private static void order(ChessBoard board, List<ChessBoard.Move> moves) {
		// Good captures first, so bad lines are dropped early.
		moves.sort(Comparator.comparingInt((ChessBoard.Move m) -> board.squares[m.to()] == 0 ? 0
				: -(worth(board.squares[m.to()]) * 10 - worth(board.squares[m.from()]) / 10)));
	}

	private static int search(ChessBoard board, int depth, int alpha, int beta, long stopAt) {
		if (depth <= 0) return captures(board, alpha, beta, 4);
		List<ChessBoard.Move> moves = board.moves();
		if (moves.isEmpty()) return board.inCheck() ? -WIN - depth : 0;
		if (board.quiet >= 100) return 0;
		order(board, moves);
		for (var move : moves) {
			if (System.currentTimeMillis() > stopAt) break;
			ChessBoard after = board.copy();
			after.play(move);
			int value = -search(after, depth - 1, -beta, -alpha, stopAt);
			if (value >= beta) return beta;
			alpha = Math.max(alpha, value);
		}
		return alpha;
	}

	// Carries on through exchanges, so it does not stop halfway through a trade.
	private static int captures(ChessBoard board, int alpha, int beta, int depth) {
		int now = score(board);
		if (now >= beta) return beta;
		alpha = Math.max(alpha, now);
		if (depth == 0) return alpha;
		List<ChessBoard.Move> moves = new ArrayList<>(board.moves());
		moves.removeIf(m -> board.squares[m.to()] == 0);
		order(board, moves);
		for (var move : moves) {
			ChessBoard after = board.copy();
			after.play(move);
			int value = -captures(after, -beta, -alpha, depth - 1);
			if (value >= beta) return beta;
			alpha = Math.max(alpha, value);
		}
		return alpha;
	}

	// level is 0, 1 or 2. Returns null if there is no move.
	static ChessBoard.Move choose(ChessBoard board, int level) {
		List<ChessBoard.Move> moves = new ArrayList<>(board.moves());
		if (moves.isEmpty()) return null;
		java.util.Collections.shuffle(moves, RANDOM);
		order(board, moves);
		ChessBoard.Move best = moves.get(0);
		long stopAt = System.currentTimeMillis() + 3000;
		int deepest = level == 0 ? 1 : level == 1 ? 2 : 4;
		// Easy mode often just plays something.
		if (level == 0 && RANDOM.nextInt(3) == 0) return moves.get(RANDOM.nextInt(moves.size()));
		for (int depth = 1; depth <= deepest; depth++) {
			ChessBoard.Move found = null;
			int alpha = -WIN * 2;
			for (var move : moves) {
				ChessBoard after = board.copy();
				after.play(move);
				int value = -search(after, depth - 1, -WIN * 2, -alpha, stopAt);
				if (System.currentTimeMillis() > stopAt) return best;
				if (value > alpha) {
					alpha = value;
					found = move;
				}
			}
			best = found;
			// Look at the best move first next time round.
			moves.remove(found);
			moves.add(0, found);
		}
		return best;
	}
}
