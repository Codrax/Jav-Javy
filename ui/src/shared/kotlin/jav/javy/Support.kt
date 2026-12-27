package jav.javy

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Branding and the "support me" banners (owner): Settings starts with "Javy, by" and the Codrut Software logo. After 3 days
 * of use a banner asks to support the developer (a red heart, a few words, a pill to the donate page, an X): on the PC now
 * and then (every 1–2 weeks, at random), on the phone whenever the app is opened (at most once a day after an X), where the
 * home screen's answer card also shows it until there's a real answer.
 */
object Support {
    const val URL = "https://go.codrutsoft.com/donate"
    private const val DAY = 24L * 3600_000

    /** Due now: 3 days after the first use, and the last X / support tap's pause is over. */
    fun due(s: JavySettings, now: Long = System.currentTimeMillis()) =
        s.firstUsedAt > 0 && now >= s.firstUsedAt + 3 * DAY && now >= s.supportNextAt

    /** The home screen's / overlay's card: due like the banner, with its own "Not now". */
    fun cardDue(s: JavySettings, now: Long = System.currentTimeMillis()) =
        s.firstUsedAt > 0 && now >= s.firstUsedAt + 3 * DAY && now >= s.supportCardNextAt

    /** The card's "Not now": the card only (owner), back on an open a day later. */
    fun dismissCard(javy: Javy) {
        javy.updateSettings { it.copy(supportCardNextAt = System.currentTimeMillis() + 20 * 3600_000L) }
    }

    /** Settings' X (or "Not now"): the phone asks again on an app open a day later; the PC in 7 to 14 days. */
    fun dismiss(javy: Javy) {
        val now = System.currentTimeMillis()
        val wait = if (javy.platform.kind == "android") 20 * 3600_000L else (7 * DAY..14 * DAY).random()
        javy.updateSettings { it.copy(supportNextAt = now + wait) }
    }

    /** The support pill: the page opens, and it's left alone for a month. */
    fun supported(javy: Javy) {
        val until = System.currentTimeMillis() + 30 * DAY
        javy.updateSettings { it.copy(supportNextAt = until, supportCardNextAt = until) }
    }

    /** The first time Javy runs: when the 3 days start. */
    fun start(javy: Javy) { if (javy.settings.value.firstUsedAt == 0L) javy.updateSettings { it.copy(firstUsedAt = System.currentTimeMillis()) } }

    /** The Codrut Software logo with white letters (for dark backgrounds), 1128×120. */
    private const val LOGO_DARK = "iVBORw0KGgoAAAANSUhEUgAABGgAAAB4CAMAAACZzTSKAAABC2lDQ1BJQ0MgUHJvZmlsZQAAeJyVkLFOwlAUhr+LJILBOMjAwNCBgUWCDsaBCYaGzRRJKE5tKV2gbW5rfAHZGFjZiItvIK/ghomJg5OPQEh0NtdqysLAmb785885/zkgXgCydRj7sTT0ptYz+9rhJwKhOmA5UcjuEvD9nnjfzti/8gM3coA1UJE9sw+iCBS9hKuK7YQbiu/jMAZxrVjeGC0QA6DqbbG9xU4olX8KNMajO7XrLzcF1+92gBxQJsJAp6nuTyzBI1x9wcEs1ew5LCdQ+ki1ygJOHuB5lWrpT0JLWr9SFsgMh7B5gmMTTl/h6Pb/ETuyqXlldAICPEa4aLTxcaihcUGdcy5/AKbWPz8bOFjoAAAAwFBMVEUjX4pe2+0A/f1fj6YQzNsCx9YAqqpLdpUBx9fU4umg1eWRpKseU3har8uTscdVqqo4lLKs0eNWZWfL3ukquMYVHR/S5e97//+Stc4AVap5eXmh4/ATOFR/f/9s3+oDvMkCu8pymrfw5OtVVapVqv9C1d+qqqoAAH8AAP8AVVUAf/8/v3+/f7+Cpr+5////AAD/f38AAAD+/v7//v4AQnp6lpwBy9r+///////////+/v/+/v7+/v4APHN3mKQB0uPVbxqkAAAAQHRSTlP8/QL25ZED92b9+vv9/e0D/qP/kvv/bgKuAwJz/wKRZ4y4DQMDZwMCAQMCBASsCwECAP0G/v/+Lq/PT3GP/v/+aCQugwAAIh1JREFUeJztnWl73LaugKVokqkd27Hr3CSn7enZz90XmWNrn/z/f3UfUisJgAQp2R5niA/t01pDidtLECSAJGfLu69/VP8Woijqum4Gqeu6KITo//S1/3eUKFGiLCRR/3yX8+T/RFE0zf393U2WZftesuzm2939fVOPtHEL93VRokT5kUCT5//56dOHXv7Qy/BfHz59+MPffvn04UOe/09RN/d3WbZPDodOl8NVss++3UnY5Pm/f/306cMnQj784W+f/veV6xwlSpRXAM27/Kf3O5ek6eXldXalGHNYSiL/0eMmya4v03T32VXWTx+iThMlyjlJIjnz7um7TZ6edmmaXidXBmJMGViTprunp933px4q37/LfwyEGQv8Ke6eokQ5O9C8//5kk12aXt8mpiZDweaQZAo1Fvn+PoImSpRzEjdoJGaSAwcyM2tu0zSNoIkSJQoTNAozLF1GY80hubagJmo0UaKcl9hBs0svAzAzoIbeQEXQRIlyXmIFjdo0HQ6JOljyE7nZuqWUmgiaKFHOSyyg2aVpb5sJ4IxSarokWyg1nyNookQ5V6FBk15e+5iAcdYkk1Jzm82kiRpNlCjnJSRo0jRZixllqrlWSs3n7HiMoIkS5VyFAM1uG84MSs1tdjw+RtBEiXK2goMmvcw2oUxPmuuj5EzcOkWJcraCgia9vA0600YlyR4fHyVoojE4SpRzFQw06eVG26ZD113JXZOUCJooUc5XENBsyJmr/YCZx6WJJp46RYmSnztoNuNMd0gmzETQRIlyzgJAsxVnpBf3gjOPx8Ut4XiPJkqU8wbNZpyZjDMDZ7JsJk0ETZQoZw2ajTjTHWbjTC8fs8P1RJoImihRzhk0u004Y+6alEazl5eE14JGzLKm0hsVE+Vl2jl2148Gml2abaHPQMw8Ph6TwyEZXSxDQGMO17DhC37FK0a4hP/yVSXxn6aeZH1DeBW198MP8isDKYZXSnDtwltHFcBrMxHyEFFp5mOeTbN56wqhgya9Xq/NLI+0NdB00hthFwaasfIypZSS6b99xu7YhkNiqkU6qrWaDbOXX7Sk1xOBdNc0Ef3KeZ7uimKX5xiDS9Ck6dVqzkh1pieLRpujdGlIuiQNAY2qsyiatqoeRqmqtpG5Xfo/skvJi7ot51IeqrKt3cVwlwD7t/gsJuvWOexdHt9g/TKnDHSoje4qm7pwt9GynKGY0rvXw6u3qnlELgpOm4mAh6icaUQ9VrbN+ChRhFlLlixAs95A0x2MsyYdNIfDYKbxAo3qw7pd0GGBiVowh64qpWhKpJSHqi1sxYi80J5GpCzbPqcV3dMiL/QqYOXIotqmFnhJIm+NL2/66QgfFGZFa/kk+AYPafFXUe2MvqdUlOD0l6o92V21R3cxpZCNljcPodLID6rNL5Vlgs9rHirvhx5K9ClRaY9VD5WsB92qYFzQY5AazWGNVC1Bs3bjpHZNGGWULbh/pN88eYBGDTiUMoO0BWfoylbDh+3QEA09duEAIqSU30KX4jH+S/RzIGiI2a9GIA4a/jeYn8QCjaudh4ZmFJPXtu6y9PorgkY8YK1ufB5YAxA2CNB/WE8LAQcmsfSMTQNe7mhjnIHrQCPj6a3CjDzSJkEzKEv95okPGoUZRyVKOejspYhcNK61nJwBPiO3qrcoRYqaSm8NNJx2lqhxdpcVM33VqV5/NdDkcBrD/hGwayAbeMhCxgOuH4WBRvZ5LQDOV4Nm5cZpMM4cH49W0PSbJy5oJCBcmJHiGLpy3DK2DNQM8Bu5qhSxxfhvC6OgUweNYG7NSrNioLsKznxot2rorUADfw83PAJ+HUYjoKrgOyeiIluBRqLGxPlq0KzaOMnwwJgNeAbN1QAapdIwQSNHHM+mYN2aMmk1zID1I7cCnRNSipRGL+jEQSP4Y9ComPnxzUs39FagAXwAA0rAZ6ASghALYSr+ue2moOlx7n4rFzQ75pVganOFH2lrtuCx9O42ZYKGP+II1bIvRbDUGcsMCNBF0PUnYPzrBZ02aITg8pxooamdypdv6I1Agze7a7sDaQR4gJheBHzKtXcKAY25iK/VaFZc1ZNe2h9tmJlswerpq3THAo1nqxCk8VhmqaEbMHIRDSts/Gu690mDRmBTiJaWOJ/zPBhDDmNe00aTOwEh8so5dJHuwwzGRD3rjUFjDOZ1oGEpNIk0+GL/f9g18UCjVBoGaLwbBW1gX84wt9UBXxM4ycvFhDxt0Hg2NH48wj7ho5H+qqCpHa0mMLuK2YuwBhW6o8e/tt0aNHobrwWNS6HppKi0cMb/Tsgj7SVoNIylOzdoAtoEPSb0WmbB1F4xcuEyFTbJF+PmlUHj6C9PQhDnKL6lQNK8KmjAq4GFo3aPOPgdSD/TE4TeOwWCxljtVoDmz1KhSSyAOVwl+yy7uby4GY26lJc2AZrlz7os/bMLNEFNAnWRoFaB/R40PY2JFDzJ53JOGDQC3vxwCrbr8eYMNEq8KmhcRhqBvgLUAL1uabYVVc1mc9Asi1wBmq/5+/R6AIHKfpssCJMk++PNzeXF+IuLvdRrRswkGXGcbYiRUyF979zwexgWJynhmX/AwFXTVzd/hU1P04gWOMmr+U74CYMmYPiBjw+8uDw30GuDhnF3W5SMkcIz0TRclXw9aBYfsAo0v48WmmQAjCTMPpOAmQgzyXiAhAWD4IGmy37feMOP96ptyFXl0ofGWk7o9NQnQPgkn77mdEFDKDSt8oQsihq/LGwu5BatSHp5kH/UW+F1QQOMNMYgEPSP6Qog6EC6WKvLxqCZv2AFaER+JxWaWYXJPi5UGCiXSSf3Wa4j7aXs9Q1XcieseydyrCgnDDVw8VbWe5UYuNXgRyndgonr8oadPXB6ahoWUkppCDFyJkvgCYMGUR2Vs8Ek2P1u4+spe5r0kOr7i+oubWcRblLbAjQAJMYFhRr7sW4yZppoaGW98QBNZY5BYhBOMyKwkUQi334hFZoBMBbCjHKRSX8D3qapF/1IqztkRf6LZdjihKh6x93hGfSOutYjeJPo4z8X6K0NFyLapdBL7XICYIZCIAV6gX/s5A1AI1qTbhjgkGfKhu4vzKog7wnoEavgbSZT5UOnjvK4mQV3SFk6NzOIjkiv0dTYn8zvrrA2HLoajlwDgo3bzAS7Gd05aQ853TTHcYFYf8wxiM6shVoNLhPWmjSY1CLJv+bFpbS63Dzw5WbvPtKmbMGSNPvaChq0OxQglp7syLhcNjG+sg3jf3iEKkdbFJDTRvODa8KipFnrkRMJpO4t/TGrQUMIPJP1FOR98paAtkxjur4GYnR1qZTz5CKIA35ZfHlx1t1dngLNLj5DVxtJAgJZiX5+DBoCM5trqlPVsPZOlFe/KdjJGA0a6xI0SZLn/2ykCaU7ZAxlZpSLj9KvicuZo3Eq3h3uLDYaIQpyxM3P4I41mnm8xG/+moYBrJzlYotdawDxO/BLzNrZNEOjUSs/2ck+YSIo0GDvxOwK2JfRPeY81iUUQ9f9DOXOpPMKdyhZzBd3d9G1Q/8EGt1WALSvaAwUuPZrX9ewnZPeaWXBukqDgQatC5wR0xKOgIbRvCJPZMepnU3XJZcPfLn0UGhmB4TJHGxxTqKcUjn2sPlmE6qJS0URa34HsZD7U4BW+M35WadnTUb85s/4ui1Agz2MaDR2W727CDSqAfj80qHQtNiHoKRZ7HXd3eVZN2ajjx9X+SrZDyZxa87htjbaWsGqMFejwebOvH+36Wy0JL/k9f10juSzfZJKDQsz2r3gee/0H2Rfwd7AWw57cjZaIQZ2yk3BRnDmyCVW2nkEMUGDzrjTB405+FTsLlAzSztiCo1xzWBRO1vXvipo7AYWsWzqqqRo5DbRmEbn2tDe63Wgwdb6ei1o8n+rbyaHx853+8QDDbgL2F3deyk0hP6DjM5xZmMQIgYuTvDGd+QKuJtfwoQLGqxSbxA0uCpC3g/BtEryPgi2MCzPX18XNJZ5KJZlaXaVJXFBFDxsG2oaZVqOvwgfNNB6sR40f20X7gee2ycGao4YaA6H/7ZYxsF7qKogq//oqoTuQCzhH8n9Cn/kou60jT9oYCcXbw80eKSYBjnrIT7CFlnF+vRrgwYx0uTTHyvCrrJUyIR39KwKdAC1hrE1GjI8VzhoBhPNfPT8sK1Sczzqnk4OIw0asIO+6tjgg8p1xsHYr9TeIxdj5PTtHhoNtfC/IdCU3iXA83GrKYR+/LVBgxhp0PGh2VWWW2y3icasYgnqjILeBzSkH3o4aIo7036y8fYJ2oKl5lTnf+SOIdskIVZ/BFfWsW/ZhHmMXMzQMBvRwkHz9rZOuNmdTACAIdqatQo25uJY5DVBYzOxCK2lG0Hs/DgmmhYELDZima/TaJCvWL91mk00kwFlW5vwmAFBB80Xqp/AkKusIw6fUV64ol7rPXKxzVNzFqCBWxkZ/Y6dpMXGeW5DF6cCmpp3163Whu709aBmwIMPdq/sXONXRKzIVwTNPxskQsSmNmGZDRfKN2qagTFrP05sSv2armphZKY5RhtipQkYuZgitX7r9AaOtws8Zjw32RuyLlCZjKiPthD9hUEjyLtuoiRPiuZ5LNyxy00rHuI90WwNmtXH239tEQ742YRvHKBJvEBDLlUewgoB7UpdETByLYDzAA1lTnxboJF300efMhF0s9j+Cz7RXxQ0UMmeR4BWS/2kaB5stffOSd0JLBh2TR9jMHX0xfLEQiQpNFvwRJoNr9SYDgj9C7Ii/8occn5pCfHWIMxj1hcHLJG0YuQBGkr3PmHQUK7EpUr25sqZjbSNa5lE9k4k0V8aNA1nBFT6c+PdRfBrLHS5gFdzQQ9gy/OK422LC0LruhSsJCnuMQ4cug1twkjxNGh8VRHufHcmEwKq1Hhc4AUaqBiN7nb8423qtsnJgoZ0vO5bq+lhQ2s2yEbIalHDlxKS6A4XhM1BU1AjoF42sv6fk9pjoqBFTDRGa/UOoebvVoGG3h9hGg1HkuIe40DIlZoj3xbcHzv9ssmQQ9sJNKhDL/IdubRGA1T6ocf5LghIcqD85EHjiDA2pzjnjWvGukApQbyIux5V8waN2fgtZmJrc/07x9NS88eYiaaEo5GhCbFBAzdi1jARZqQJQ4Zw/0ltnG5PknSH48MGSs1xj2Vp6ZIGC0lDT3e/wcFIBwh+w9dFbBoNRNxYvhM0/fJKk/Z0QYM6fOA5s3lJxR0mGrSKJNGrwiZbazRQuaiG/bzWRtKPq0IC2pgf7w6+ruqN6FEiCDS4U+Xyno9vPJq+Bkn9jQCNTNf00adAwqFb3gtOuOfbAXsetBRWStE1SyQ9bVs8SAHDe1s9BrrRdsXidEDDjDZV1mh6claqaVcVBzOCb+Arx8gIAQ1qpBH6oDTvvvQ1ZplosAMmUo/y9d6Wz8HQQfPqEAyaxrxGM5KgkyH0Pl6s9kjAHBAkaO553epc29BSaNVvkyXSBhpiF8CJR4MGvlqGaz1Z0NitNHrpKj25WKmAIjrUMFJOADSokUbo7Sy7tQTrCXgbDKwMKj5uulpOFBuo0ZjPYIGvtCgcm4JGplY5qrRw3qdPR86h0+FwwNwqkchAvpfZXx00RNpkV5w+KlSf1scnDBrO5mlsPiN3PKKAMkCDGe9PAjRQQWt60GgzVJgl95YW86fu/GCDCc9yUXDZ0GB6ccbg0ht5a41myAp3PD56KTU3pk34eNwfOpVbwdyWoaCBLRF26MRJks7RxcUGoBlXnNVJW04ZNNZo2Y6s2SE7XWyPeiqgAT8pe9Ash3aFqjiwJZg7J8xdD55/BAYn17KKbgyaKSvc8dGPNL1NeApbfsQ3TvKiDgEa7906a+6wrlIgZtwA0JDeV6Exs98GaDxH8XJHjIDGfQLgs0d9cdDUWNg2YZhkjA/ts3cDdQWygrgww3CSCgONno9+W9Akulpy43ulRoHmeJTqzGElaHgXnB09zTvhZG/6Xwo0cxiFNwAaPPQdJ8PkVqApTgY0Zn0KBRqjEOP/yBXV7UkAemvh4GDWu9kCNJXhHvusoMl8bcLq5x+P+ys8W3cEDUdKbX9x+qDJqXimhCyO7X8s0ED7US0naw3+jzbt5UYdvAxRSownmvlMEtk7rQWNzBmiFxIOmo+IqxPMp/3Rf/uUgUzdzvjkz6nRvLGtk0ozYvbxaYNGLX1osg5cZqX/x9o6oYqJ0P9fb5Fpwb075C6eXjLtauDeO/mCpj8gdLb7Co0GJlPZezp02zFDHW8/mzGYAxpxSqCRvs9wQTpx0PShk4u28ts9/WjGYPROnUCogrCnch1uA/PP4oaL69zJEzTydBA5uQq+sMcCzeP+Zy+lZm/FDHVhD4nsFQYapl/RixxvB9poMK315EEzoLnmsWY4F/kBQQOBIcxbM6Dl5YeYgfKgPkG7NMFmBNk6fLdOlcp3sxFooAtCd4Xc8D1mP/tYasZs3jbQvPshL+zx79F42EvfDmgGFwNRt4wxPUYpC7mwd8L3aMBtwlJiBdwDhvZhzF3SaWa2NIlRtwBjsH4RIQQ0lQU0hi14lJ9/9rEJm1njmE6VxDr1dlwQENMBUb5bzOzvbwE0M2uK2pIuWGvIkA0zstMlrj35tPFGoDFGQSXt5FiGYhM+tT2oDOah4JFeK+h4W7tFgw3wVhSTAwPtTIaFiUBswSNpfLZPN8SV4OEdRJiI13OqpDJMrPV1WgEa/bPfDGhUsUO166ZkqDRAj6Uy41iqSLvJv7xGY35DQfhqt8ZBdeMy0ZTW8WHLXhcKGiNLUXBKXCzwFQWax8xLqbnYd5jjtj0ezXOFiXCDZpMwET7e2z/UzWC0LQZHURo2fbeQySy2UkBfMh7N8DO9AwrdK3/a5TXGilQ6dk7At9uoCuIzuf5msEEz35S4/e8SgYTyRGzBM2k+brN9+gs3+eQ2ga8YI5fyG3+2eDR1Uc8KZt2gBlQ9CfibAk1f+hgiAT/27luStKBvFtVjRQWCQGP+qtazC+JjAknX5Ng5LXIK9wK70gGaRhuDhBFfNwQFxgwWIDh5d8gozsjt07/4kIa2CeMxg/2jxyJFhOzAsFx0wy+eMcKeITVys5ZKdGj+8URBs4ANnpy8B41/KE+vdSFcoQkGjd6oja6s1EQUYWG9cAfVZRBF037ayvHeLpAxuPSaWpFuxbyxR9mCJ9L4bp+wnVPya46dOvnGw5dNZ0h/Q8Erl4LqRHKs+2k0VGx1XjwaGAlEy099oqBxT97+f8LaoVZR9Q3+IZ5PJGYwnuItN5EyPKbjp3BcgwE1A2K2r2nEYcSjQRYELX/4VgnkXKD5uP/NS6m5OSCWGnm6jSaQQ3QRe7oVlOFoNgJH/g5LWnOPLAhkYjPO3R4shqL16mf7JjSaRe2IieCfbmWTpBXPCRp9SldmYHJstDdGT0ATjYcvGbYf4EXYQww5mlodnBL33tzekLbg0VBz9S8+94Sx7ZM8dBLsqUqPOQEi0vUB7XxHrhBbJJDDMElvwLBLhIgq1p4+aOCBJrt5RtB4LS9Y3KKQdYEjocZg/WeV1shEEtTW+A1AgEcgDsK+wokZjK3SW4AGJnaibcEjaTy3TzAnbveXgGSPaH/ix0sbpMSdTli9MlWSuis3ODniQz67zTFTXHvdI1oNGv5URHA+ggbLTyp8NrqnkhKXaFWhZcOdQbMcMKX+KnMVcUaAR2X5tdzg5LZY8eGgyYFbpc0WPJHGb/tkKDW4SyVVS3rMkZYVLJmz5ZwcI8TCuZgNGkS39cy9jewJpsfYLlxeN6OfATRUAcgqMoVtKn1OG5GGDkiV/ryg0Qdg0eApBZb1rvRGMMer8InCsShUS3HOy4JgUYjDT51y424w6oCAkWaFTVjeC/5XXg/BK0MsywryF8said2rFt4jF1tyJn2ErdGQaZ34/PC6l/IMoCE9y6C+Nl1+gU1nYyM0ZQWsC4G1400so6p1y7Dv6yYs4IASsnPSTAbcvE62Oq8AjdCv7DlswRNprvyUGu1KjbyuR48iCG4yQ7CP7ZVuEezhpWmEN3LRK3mW8Y9PR4vDCndHhKxIzwsamBaU0mho0MBZRKbiwvTPeRU5GdBordKUaMX0xtdO5czqh+2cTLdLHmiAWt1usXX6L/0mDemAYKLGkzQLm7Bl50TMV5RLmD1ntloglyCNYGHWtWK56jBGrhwVyOnt/CQbNMC8TezobSmWfQxUG4AGvo5IFEfr5NjyQiiymCVY0+1PBDTaZ7QVMfU1a7DlNWitWbIcyVyNpiCHRHDubVnqpX7oZM1vO8ixJ43n9qmbD7cRj8qpmiXqAgrntk33QRcAlDToxWxyMKDu98rpH/NqXaqcXI3GtpqACiOjHuNm86yggZtd/H2WG8BYIUa02qkQpNuHHG0nBRqtF0oqsYVmDcZahqwWV+oA0NBOU2tAI5YH0N0h44BGpaD87bffEp90LNfj9ikrrKApCHd1YZz3YwNu8QCyApilKEZgV1a1na3jqql6CL1ir4Ul4oIGria4oj18KKgQ1i6FF2i872KjV7yQhcGypUPDDyDhUPDIxNrcPQnQWG69CO0giHgKxpLxjQMDs3d75N72Ac20abVdv07kT++uOz9b8JDfoOsOfnlzLxOp1HTJnUCvBVsbv1F5x+w3GO0Drm8VvUHQ27jmoSAYueYHU4GetItOXNAI3CuTtgINFZr+BVvPds92C9CgyuNwHXip9Nl2uugtkT7QoN7t2GPa0cqpgIawqVQ6aIinjC4L9IdUsoAEGzTmc1aNhiNJnn/Nf7+cIzrwbMGPMvC4fDw5dHu/KDWHQ3f7u7WviJtJKrLg/FDjOsvDeSUD1y2LQT1wNNOHK/UbHXPFPv5J0IAY04vZWOLsHKeyhJ6Dm88BGqy/VNDjiRLEl2kLAzrl+mKsrjjmrbRTAQ2x12mXvyefMk00sFYlJWQje4CGDD+MnGiWDGkUaN6nWZf4gOaYXc0JtbsDd/t0cXl5LX+Vvrf3FYX5qq2VX3xRNPjs1tMgETcp+1LUJRwqDJy20wjfHdvHPwkakCPeuneaKyRrhAdkEM8KGkqtl581PYJ+2RIBZK7LspGdLv9O1M506DkV0BD1qfWvJQ6tgYkGJvSmhPIO9gENmj4c/xNL2kT6Nv45TWeVxnHodIT5DbrO5ZFwcXnzMdsnKtXuoUvS97adk6s29G0CoG7ShJAYrriB7QJB4xj/5PS3gIa8hd4vK8Qfrea6LUADb/xOn9U2TdNQWp8jbpNePZbieDqgIc0vhTG6iPgZ5s4JWE1Ie0hrsbhzQVPTWtEK0Lz/ns4n3A4HhD4rHHD4vkSLv7i4vDkOhJHSP329c4LGI5OzT/wOnhiHs6GgMSOTMUFjzdYedpnC7ua1HjShDV1t0tAgjNzJgKZmfW6DPQWCcBbsS6y2OASvDZqnNB3Y0TlAczzulUFXl6Q76FdqBsAYhBmglDpBE3YNEjZa0K1tc54Fjn83roSv2kpZaRxinxmbgCZoYYCX7MMw6rRmvBZoUD2vZI0uEFbc/ArSocZytucBmoK+zLUGNLunUaWxmWiQXdPynt/FpMLMgMFieV7v3KAJIQ12pSTAsx7Ri0JAw8BVEGj8P4a8YbsdaMIWBrgoh4xiSKsTAQ2xK2rMcYHiCAT7tUcDtn/xHBPptUHz/SlN+7s0VtBYs8J1yUKFmVQdJBJN+vTdDRpZV7+hixoihLdOA2dZEGjkDZB8I9AY1kPPVd81zTYBzVYA9B/GSOqj0wENVpkCgAbBkdEFNp+AnB9qZAVo2q1AM6o0FgcEZZyxiLlHwiVJdyzQ+N4coEKzeJIGmWQhoIF3Wj1AY0846EkaMznUM4HGf2HA37K+dqcEGmzgCLAC2QO44s/oUcfNFxN7pxWgKTcDzW5QaSjQHOXNGTdHXNLdpk880Mhm4TNCZTdGS/EaukARCQIN6jCxFWj85qKTM1uBxpc0xEvQMHx0IUjtTgk0yH6yhKkfcV8ZvSCfKpExDTxAAy5zbQaap/RakYCwBbtyaXM5k6RPXNDIqnGnFOEuqUrBfQxYafnCQANy2RKlcIPJwAhI7LnIYMZWoPFbGDCiexfDbOjXAg3lKZo7vhcx0ZDX/vHXghLLtaBZxBVbC5qn9FZ5FKDazHETzChL8NPTjgkaNiOwhU1vNlbjQM8aeiRYSpG35vM1oHEa/ti7SnQmPhdo1MJQrSC6ZzHKPSE/bdDUrKPRClTNsNAw+TC9FpaomsADNMCOPV6R2AA0uzTBbcEb7ZrGjRNboxkGnWtOSdcElxmCsUoS49YPNGXvkZVvChokijmjWSw1eibQKI/Hxs0I6QViD+DMKKaUvc5r6FcEDRw5AjEqkXHxyWLsNaJKZIPGcpy+AWjk5gkDzUa7pmnj5AMaNZasc0r5LjGW7bywjt3ee4/4LXMDVzXyWjhZCne0IDHIUU9oB2osNXou0PRId6gjnA5TUTes3SX93rgN/Yqg4UQgE670eexY0ZYSVao5H9DAqLGrQFMuQSNPnoAtWGJmG+m6q3TnC5p+slBOLlWrBhxnOgmLk3UpCWGJ82nXaKqqKsu26V0+LaVwr0JAEwxm0ZX/g2oWV40c1VsBmv6d9HdxO8zeXcrRkowjvWl9giPK8X8sQH/rrjS+OycacHzQIBdDp1iI6zWap116a9iC5ZH2NrsmSRppoPEGzRBhQA47PWGodLazTW1QjPyH6Y5Zla06KXRkEXLJ4ks9SuE/StenNvyIKtUuTPzy38aXwb2zbkqjv5TvJ7vDpupppbAK8Who3pesKI31Y+F4KKBC1E/4JZFPiiDRQPOUXmqcOUov7a0wMxpovEEzDytR1HUtnfTq0S/Yq9uFUUxdyxREi/LDhdf77NLYbx3+JSvUy+gvveHX+Ms0quf+Cukw0F1zIc/x1VGWsnUT66B5SrPH41G7CLwdZwYDTQho0JkcMrdhMSxEuIHNfjnrN+wnsb/6Qy+kMpwS137XVt3l99KX12hy10P+X0C9l18S+eUiSAzQ3D6HDdjkTAhokCqGlLBdKSck3qPwbX3XaVYuip+YoJnVmSGE3jaSLDkTDJooUaL8EKDpbcHHbY0zhj4TQRMlynmD5vMAms2OtGfODAdOETRRopyhQNAcj9m1kSp7A84sMBM1mihRzhw0x+PjMfs8BqfZRJJuPteOoIkS5SxFB83t8ZjdylPuDUnTHUzORGNwlCjnDZrs8+fhjnC20Q2aLrk2ORNBEyXKeW+desyoq3sbGWp0M3AETZQo5yjG8fZC0vR29Ql3dwW2TVGjiRLl/IQGzdNOKjWcMMAkZlB1Jm6dokQ5O7GAZq1SI60zKGeijSZKlDMTK2iedqmMuhfCmq5LbgnMRNBEiXJuYgeNVGquA3wrFWYw60wETZQo5ygu0IRoNQvMxK1TlChRRtBQe5wJNbcTa+xeUH0W3IzcNEWNJkqUswXNTzaNZkDN9a08gnKpMl2XZJQJOIImSpRzFQWad3aVZjezht5EKVVGUUY+bi3v++5djEcTJco5SZIr0vzklD/96R+//nr3LdsnV0Oa7aUcJGT+8u3u13/89Cd3WZEzUaKcH2h8cp8U9Ze7bxI3o1wlyX6fffv265cxlx1DYny9KFHODzT5uw8M+fT3r+phIYqirpsvX77c33/58uWLSibQM+aPf//EKSlyJkqU/Kzk/wEXsACIXImzCAAAAABJRU5ErkJggg=="

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    val logoDark: ByteArray by lazy { kotlin.io.encoding.Base64.decode(LOGO_DARK) }
}

private val Heart = Color(0xFFE5303A)

/** Settings' first thing: "Javy, by" and the logo. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BrandBanner() {
    val logo = remember { Pictures.decode(Support.logoDark) }
    // The label on the left, lined up with the logo's edge (owner); the two centred together.
    Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Javy, by"), color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            if (logo != null) Image(logo, "Codrut Software", Modifier.height(32.dp).aspectRatio(1128f / 120f), contentScale = ContentScale.Fit)
            else Text("CODRUT SOFTWARE", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(tr("Developed by {0}", "Codrut Petculescu"), color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            // The developer's links (owner): pills with icons, on the left under the logo; Email me orange, Support me pink.
            val uri = androidx.compose.ui.platform.LocalUriHandler.current
            androidx.compose.foundation.layout.FlowRow(Modifier.widthIn(max = 302.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (l in LINKS) {
                    val tone = l.tone
                    Row(Modifier.clip(RoundedCornerShape(50)).background(tone?.copy(alpha = 0.22f) ?: Color.White.copy(alpha = 0.08f))
                        .clickable { runCatching { uri.openUri(l.url) } }.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(l.icon, null, tint = tone ?: Color.White.copy(alpha = 0.85f), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr(l.label), color = tone ?: Color.White, fontSize = 14.sp, fontWeight = if (tone != null) FontWeight.Medium else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

/** [tone]: a coloured pill (owner: Website blue, Contact green, Email me orange, Support me pink); null = the plain one. */
private class Link(val label: String, val url: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val tone: Color? = null)
private val Pink = Color(0xFFFF5FA2)
private val Orange = Color(0xFFFF9A3C)
private val Blue = Color(0xFF5AA9FF)
private val Green = Color(0xFF4FD18B)
private val LINKS = listOf(
    Link("Website", "https://www.codrutsoft.com/", OpenInBrowser, Blue),
    Link("Contact", "https://go.codrutsoft.com/contact", Icons.Filled.Person, Green),
    Link("Email me", "mailto:codrut@codrutsoft.com", Icons.Filled.Email, Orange),
    Link("Support me", "https://go.codrutsoft.com/support", Icons.Filled.Favorite, Pink),
)

/** What the support banner and card say. */
private const val ASK = "Hey! Javy is made by me, one developer. And I really did spend quite a few all-nighters working on Jav. So if you could support me, I'd be really grateful! :)"

@Composable
private fun SupportPill(javy: Javy, onLight: Boolean) {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    Row(Modifier.clip(RoundedCornerShape(50)).background(if (onLight) Color(0xFFFDE8EA) else Heart.copy(alpha = 0.22f))
        .clickable { runCatching { uri.openUri(Support.URL) }; Support.supported(javy) }
        .padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Favorite, null, tint = Heart, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(tr("Support me"), color = if (onLight) Color(0xFFB0202A) else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** Heart, the ask, then the pills, all on the left (owner): the Settings banner and the phone's home card. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SupportBody(javy: Javy, onLight: Boolean, onNotNow: () -> Unit) {
    val ink = if (onLight) Color(0xFF15151C) else Color.White
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Favorite, null, tint = Heart, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(12.dp))
            Text(tr("Support Javy"), color = ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(tr(ASK), color = ink.copy(alpha = 0.85f), fontSize = 15.sp, lineHeight = 21.sp)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SupportPill(javy, onLight)
            Box(Modifier.clip(RoundedCornerShape(50)).background(if (onLight) Color(0xFFF0F1F5) else Color.White.copy(alpha = 0.08f))
                .clickable { onNotNow() }.padding(horizontal = 14.dp, vertical = 8.dp)) { Text(tr("Not now"), color = ink, fontSize = 14.sp) }
        }
    }
}

/** The Settings banner: shown only while [Support.due]; the X or "Not now" puts it away. */
@Composable
fun SupportBanner(javy: Javy) {
    val s by javy.settings.collectAsState()
    if (!Support.due(s)) return
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardBg)) {
        Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 40.dp, top = 16.dp, bottom = 16.dp)) { SupportBody(javy, onLight = false) { Support.dismiss(javy) } }
        IconButton({ Support.dismiss(javy) }, Modifier.align(Alignment.TopEnd)) {
            Icon(Icons.Filled.Close, tr("Close"), tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(20.dp))
        }
    }
}

/** The phone's home screen, opened with nothing answered yet (owner): the answer card shows the support ask. */
@Composable
fun SupportCard(javy: Javy, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth().widthIn(max = 560.dp).shadow(18.dp, RoundedCornerShape(24.dp)), shape = RoundedCornerShape(24.dp), color = Color.White) {
        Box(Modifier.padding(18.dp)) { SupportBody(javy, onLight = true) { Support.dismissCard(javy) } }
    }
}
