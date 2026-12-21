package b23.csa.client;

import java.util.HashMap;
import java.util.Map;

/** Pinyin lookup for the Hanzi used in Minecraft item names (generated offline). */
final class Pinyin {
    private static final String DATA =
            "一yi丁ding三san上shang下xia不bu与yu丘qiu丛cong丝si中zhong丹dan为wei主zhu举ju义yi之zhi乐le书shu了le于yu云yun互hu井j" +
            "ing交jiao人ren仙xian令ling休xiu传chuan伤shang位wei体ti作zuo你ni佳jia例li侦zhen信xin傀gui催cui像xiang僵jiang儡l" +
            "ei充chong光guang克ke兔tu入ru八ba公gong兰lan兵bing具ju兽shou再zai冰bing冻dong凋diao凝ning凡fan刀dao刃ren切qie利l" +
            "i刮gua制zhi刷shua刻ke削xue剑jian剧ju剪jian力li动dong助zhu劫jie包bao化hua北bei匙shi匿ni十shi升sheng半ban南nan卜bo" +
            "占zhan卫wei危wei卵luan压ya原yuan去qu叉cha友you发fa古gu只zhi可ke台tai史shi右you叶ye合he名ming向xiang告gao周zhou命m" +
            "ing品pin响xiang哞mou哨shao哭ku唤huan唱chang商shang啸xiao喷pen嗅xiu嘎ga器qi嚎hao囊nang回hui团tuan围wei图tu圆yua" +
            "n土tu在zai地de坏huai坐zuo块kuai坯pi垂chui型xing垫dian埋mai城cheng基ji堆dui塑su塔ta塞sai墙qiang墟xu墨mo士shi壳ke备" +
            "bei外wai夜ye大da太tai失shi头tou夺duo奇qi套tao女nu奶nai姆mu子zi孔kong字zi存cun孢bao守shou安an定ding宝bao实shi室shi" +
            "害hai家jia容rong密mi富fu导dao射she小xiao尖jian尸shi层ceng屋wu屏ping展zhan属shu山shan岗gang岩yan岸an巢chao工gong" +
            "左zuo巫wu已yi巴ba市shi布bu帜zhi带dai帽mao干gan平ping幸xing幻huan幽you庄zhuang床chuang库ku应ying底di庙miao府fu废f" +
            "ei开kai异yi弃qi式shi弓gong张zhang弩nu弱ruo弹dan强qiang形xing影ying径jing循xun徽hui心xin快kuai怕pa性xing怨yuan怪" +
            "guai息xi恶e恸tong恼nao悦yue悬xuan悲bei感gan成cheng或huo戟ji所suo扇shan手shou打da把ba投tou抗kang折zhe护hu拉la择ze" +
            "拴shuan拼pin挂gua指zhi按an挚zhi挡dang挽wan捆kun损sun捷jie掌zhang排pai掠lue探tan掷zhi插cha收shou放fang效xiao斑ba" +
            "n斗dou料liao斜xie斧fu方fang旋xuan旗qi日ri时shi明ming星xing晶jing暖nuan暗an暴bao曜yao曲qu有you望wang木mu未wei末mo" +
            "朱zhu朵duo机ji杆gan杉shan材cai村cun杜du条tiao杨yang板ban极ji构gou林lin果guo枝zhi枯ku架jia柄bing染ran柱zhu栅zha标b" +
            "iao栏lan树shu校xiao株zhu样yang核he根gen格ge栽zai框kuang案an桦hua桶tong梯ti棍gun棒bang棕zong植zhi楼lou模mo横heng" +
            "樱ying橙cheng橡xiang欢huan正zheng武wu死si残can殿dian母mu毒du比bi毛mao毯tan民min气qi氧yang水shui汐xi汤tang沉chen" +
            "沙sha河he治zhi沼zhao沾zhan泡pao波bo泣qi泥ni泪lei泽ze洋yang洞dong活huo派pai流liu浆jiang测ce浓nong浪lang浮fu海hai涂" +
            "tu涌yong涡wo液ye淡dan深shen混hun渐jian渗shen游you湿shi溅jian源yuan溯su溺ni滑hua滞zhi满man滨bin滴di漏lou漠mo潜qia" +
            "n潮chao激ji灌guan火huo灯deng灰hui灵ling炉lu炖dun炭tan炸zha点dian炼lian炽chi烁shuo烈lie烛zhu烟yan烤kao热re焦jiao" +
            "焰yan煤mei煲bao熊xiong熏xun熔rong熟shu燧sui爆bao爱ai片pian牌pai牛niu牡mu牧mu物wu犰qiu状zhuang狐hu狳yu狸li狼lang猪" +
            "zhu猫mao玄xuan玩wan玫mei环huan现xian玻bo珀po珊shan珍zhen珠zhu球qiu瑚hu瑰gui璃li瓜gua瓦wa瓶ping甘gan甜tian生shen" +
            "g用yong甲jia画hua界jie留liu疑yi疗liao疣you白bai的de皮pi盆pen监jian盒he盔kui盘pan盛sheng盾dun眠mian眸mou眼yan睡sh" +
            "ui矛mao矢shi知zhi矮ai石shi矿kuang砂sha砖zhuan砧zhen砾li硫liu碎sui碗wan磁ci磨mo示shi神shen祥xiang禁jin秆gan种zho" +
            "ng移yi稠chou穴xue空kong竖shu竹zhu竿gan笋sun笔bi符fu笼long筏fa管guan箭jian箱xiang簇cu类lei粉fen粒li粗cu糕gao糖tan" +
            "g索suo紫zi红hong级ji纳na纸zhi纹wen线xian组zu细xi织zhi绊ban绒rong结jie络luo继ji绯fei绳sheng绵mian绿lu缓huan缠chan" +
            "罐guan网wang置zhi羊yang美mei羽yu翅chi翠cui翼yi者zhe耕geng耳er肉rou肋le肥fei肺fei胎tai胡hu胸xiong能neng脂zhi脆cui" +
            "脉mai脑nao脚jiao脾pi腐fu腾teng腿tui膏gao膜mo臂bi自zi至zhi船chuan色se花hua芽ya苍cang苔tai苗miao苦ku英ying苹ping茎j" +
            "ing草cao荒huang荚jia荡dang荧ying荫yin药yao莱lai莲lian菇gu菊ju菌jun菜cai菱ling萎wei萝luo萤ying营ying葱cong葵kui" +
            "蒲pu蓄xu蓝lan蔓man蔗zhe蕨jue薯shu藏cang藓xian藤teng蘑mo虚xu虞yu虫chong蚀shi蚪dou蛋dan蛙wa蛛zhu蛮man蜂feng蜘zhi蜜m" +
            "i蜡la蝌ke蝙bian蝠fu螈yuan螨man螺luo蠹du行xing衣yi袋dai被bei裂lie装zhuang裤ku西xi覆fu视shi角jiao解jie讲jiang设she" +
            "识shi试shi诡gui调diao谜mi豆dou豚tun豹bao贝bei质zhi赛sai赭zhe足zu跃yue跳tiao踪zong身shen车che轨gui轮lun轻qing较ji" +
            "ao辅fu输shu边bian迅xun运yun这zhe远yuan连lian迟chi迹ji追zhui送song选xuan造zao道dao遮zhe避bi邸di郁yu酵jiao酿niang" +
            "采cai釉you重zhong野ye量liang金jin针zhen钓diao钟zhong钥yao钩gou钮niu钻zuan铁tie铃ling铆mao铜tong铠kai链lian锁su" +
            "o锄chu锅guo锈xiu锚mao锤chui锥zhui锭ding锹qiao锻duan镐gao镜jing镶xiang长zhang门men闪shan闭bi间jian阱jing阳yang" +
            "阶jie阻zu附fu降jiang险xian陶tao陷xian隐yin障zhang雇gu雕diao雪xue雷lei需xu霜shuang青qing静jing面mian革ge靴xue靶b" +
            "a鞍an鞘qiao音yin页ye顶ding须xu颂song颅lu频pin风feng飘piao飞fei饰shi饶rao首shou香xiang马ma驳bo驴lu驼tuo骆luo骡luo" +
            "骨gu骷ku骸hai髅lou高gao鬼gui魂hun魔mo鱼yu鱿you鲑gui鳕xue鳞lin鸡ji鹃juan鹉wu鹦ying鹿lu麦mai黄huang黏nian黑hei鼻bi龙" +
            "long龟gui";

    private static final Map<Integer, String> TABLE = build(DATA);

    private Pinyin() {}

    private static Map<Integer, String> build(String data) {
        var map = new HashMap<Integer, String>();
        int i = 0;
        while (i < data.length()) {
            int cp = data.codePointAt(i);
            i += Character.charCount(cp);
            int start = i;
            while (i < data.length() && data.charAt(i) <= 0x7f) i++;
            map.put(cp, data.substring(start, i));
        }
        return Map.copyOf(map);
    }

    // Single-character transliteration cannot resolve these Minecraft-name pronunciations.
    private static final Map<String, String> PHRASES = Map.of(
            "重生", "chong sheng", "音乐", "yin yue", "快乐", "kuai le",
            "闪长岩", "shan chang yan");
    private static final Map<Integer, String> CORRECTIONS = Map.of(
            (int) '地', "di", (int) '绿', "lv", (int) '长', "chang",
            (int) '钻', "zuan", (int) '溅', "jian", (int) '镐', "hao");

    /** Pinyin syllables joined together, with ASCII letters and digits kept in lower case. */
    static String syllables(String text) {
        return String.join("", words(text));
    }

    /** First letter of each contextual syllable, used for initials search. */
    static String initials(String text) {
        var out = new StringBuilder();
        for (String value : words(text)) if (!value.isEmpty()) out.append(value.charAt(0));
        return out.toString();
    }

    private static java.util.List<String> words(String text) {
        var out = new java.util.ArrayList<String>();
        for (int i = 0; i < text.length();) {
            String phrase = null;
            for (String candidate : PHRASES.keySet()) {
                if (text.startsWith(candidate, i)) { phrase = candidate; break; }
            }
            if (phrase != null) {
                out.addAll(java.util.List.of(PHRASES.get(phrase).split(" ")));
                i += phrase.length();
                continue;
            }
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            String value = CORRECTIONS.getOrDefault(cp, TABLE.get(cp));
            if (value != null) out.add(value);
            else if (cp < 0x80 && Character.isLetterOrDigit(cp)) out.add(String.valueOf(Character.toLowerCase((char) cp)));
        }
        return out;
    }
}
