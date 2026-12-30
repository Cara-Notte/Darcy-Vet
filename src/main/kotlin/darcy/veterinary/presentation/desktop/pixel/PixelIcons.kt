package darcy.veterinary.presentation.desktop.pixel

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Lines of equal length, with a # for each filled pixel. */
internal class PixelGrid(drawing: String) {
    private val rows = drawing.trimIndent().lines()
    val width = rows.first().length
    val height = rows.size

    /** Each row's filled pixels as pieces: column, row, length. */
    val pieces: List<Triple<Int, Int, Int>> = rows.flatMapIndexed { y, row ->
        require(row.length == width && row.all { it == '#' || it == '.' }) { "Row $y is not $width pixels" }
        Regex("#+").findAll(row).map { Triple(it.range.first, y, it.value.length) }
    }
}

/** [grid] in one colour, at the largest whole number of real pixels that fits, in the middle. */
internal fun DrawScope.drawGrid(grid: PixelGrid, color: Color) {
    val pixel = minOf(pixelSize(size.width.toInt(), grid.width), pixelSize(size.height.toInt(), grid.height))
    val left = (size.width.toInt() - pixel * grid.width).floorDiv(2)
    val top = (size.height.toInt() - pixel * grid.height).floorDiv(2)
    for ((x, y, length) in grid.pieces) {
        drawRect(
            color,
            Offset((left + x * pixel).toFloat(), (top + y * pixel).toFloat()),
            Size((length * pixel).toFloat(), pixel.toFloat())
        )
    }
}

/** An icon of 12 x 12 pixels. Null as [description] when a word beside it says the same. */
@Composable
fun PixelIconImage(icon: PixelIcon, description: String?, color: Color, size: Dp = 24.dp) {
    Spacer(Modifier.described(description).size(size).drawBehind { drawGrid(icon.grid, color) })
}

/** Pixel icons for the desktop interface. */
enum class PixelIcon(drawing: String) {
    TODAY(
        """
        .##......##.
        .##......##.
        ############
        ############
        #..........#
        #..##..##..#
        #..##..##..#
        #..........#
        #..##..##..#
        #..##..##..#
        #..........#
        ############
        """
    ),
    PETS(
        """
        ...##..##...
        ...##..##...
        ##.##..##.##
        ##........##
        ##..####..##
        ...######...
        ..########..
        .##########.
        .##########.
        .##########.
        ..###..###..
        ............
        """
    ),
    REPORTS(
        """
        .........##.
        .........##.
        .........##.
        .....##..##.
        .....##..##.
        .....##..##.
        .##..##..##.
        .##..##..##.
        .##..##..##.
        .##..##..##.
        ............
        ############
        """
    ),
    SETTINGS(
        """
        ..##........
        ..##........
        ############
        ..##........
        ..##........
        ............
        ........##..
        ........##..
        ############
        ........##..
        ........##..
        ............
        """
    ),
    LOCK(
        """
        ...######...
        ..##....##..
        ..##....##..
        ..##....##..
        ############
        ############
        #####..#####
        #####..#####
        #####..#####
        ############
        ############
        ............
        """
    ),
    PLUS(
        """
        ............
        .....##.....
        .....##.....
        .....##.....
        .....##.....
        .##########.
        .##########.
        .....##.....
        .....##.....
        .....##.....
        .....##.....
        ............
        """
    ),
    MINUS(
        """
        ............
        ............
        ............
        ............
        ............
        .##########.
        .##########.
        ............
        ............
        ............
        ............
        ............
        """
    ),
    LEFT(
        """
        ............
        .......##...
        ......###...
        .....###....
        ....###.....
        ...###......
        ...###......
        ....###.....
        .....###....
        ......###...
        .......##...
        ............
        """
    ),
    RIGHT(
        """
        ............
        ...##.......
        ...###......
        ....###.....
        .....###....
        ......###...
        ......###...
        .....###....
        ....###.....
        ...###......
        ...##.......
        ............
        """
    ),
    EYE(
        """
        ............
        ............
        ...######...
        .##......##.
        ##...##...##
        #...####...#
        #...####...#
        ##...##...##
        .##......##.
        ...######...
        ............
        ............
        """
    ),
    EYE_OFF(
        """
        ............
        ............
        ............
        ............
        #..........#
        ##........##
        .##......##.
        ..########..
        .#..####..#.
        #...#..#...#
        ............
        ............
        """
    ),
    ALERT(
        """
        .....##.....
        .....##.....
        ....####....
        ....#..#....
        ...##..##...
        ...##..##...
        ..###..###..
        ..########..
        .####..####.
        .####..####.
        ############
        ############
        """
    ),
    PRINT(
        """
        ..########..
        ..#......#..
        ..#......#..
        ############
        #########..#
        ############
        ##........##
        ##.######.##
        ..#......#..
        ..#.####.#..
        ..#......#..
        ..########..
        """
    ),
    NOTE(
        """
        .########...
        .#......##..
        .#......###.
        .#........#.
        .#.######.#.
        .#........#.
        .#.######.#.
        .#........#.
        .#.####...#.
        .#........#.
        .#........#.
        .##########.
        """
    ),
    PAY(
        """
        ............
        ............
        ############
        #..........#
        #.#..##..#.#
        #...####...#
        #...####...#
        #.#..##..#.#
        #..........#
        ############
        ............
        ............
        """
    ),
    ARRIVE(
        """
        .....#######
        .....##....#
        ..#........#
        ..##.......#
        ######.....#
        #######....#
        #######....#
        ######.....#
        ..##.......#
        ..#........#
        .....##....#
        .....#######
        """
    ),
    CLINIC(
        """
        .....##.....
        ...######...
        .##########.
        ############
        .####..####.
        .####..####.
        .##......##.
        .##......##.
        .####..####.
        .####..####.
        .##########.
        ............
        """
    ),
    PRICES(
        """
        ............
        .######.....
        .#######....
        .##..####...
        .##..#####..
        .##########.
        .###########
        ..#########.
        ...#######..
        ....#####...
        .....###....
        ......#.....
        """
    ),
    LANGUAGE(
        """
        ...######...
        ..#..##..#..
        .#..#..#..#.
        ############
        #...#..#...#
        #...#..#...#
        #...#..#...#
        #...#..#...#
        ############
        .#..#..#..#.
        ..#..##..#..
        ...######...
        """
    ),
    SHIELD(
        """
        .....##.....
        ...######...
        ############
        ######....##
        ######....##
        ######....##
        ######....##
        .#####...##.
        .#####...##.
        ..####..##..
        ...######...
        .....##.....
        """
    ),
    BACKUP(
        """
        ###########.
        ##.####.####
        ##.####..###
        ##.####.####
        ##......####
        ############
        ############
        ##........##
        ##.######.##
        ##........##
        ##.######.##
        ############
        """
    ),
    HELP(
        """
        ...######...
        ..########..
        ..##....##..
        ........##..
        .......###..
        .....####...
        .....###....
        .....##.....
        ............
        .....##.....
        .....##.....
        ............
        """
    );

    internal val grid = PixelGrid(drawing)
}
